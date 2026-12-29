// Cubism runs on the libGDX GL thread. All JS is packaged in the application.
#include <jni.h>
#include <android/asset_manager_jni.h>
#include <android/log.h>
#include <GLES2/gl2.h>
#include <algorithm>
#include <memory>
#include <vector>
#include <unordered_map>
#include <functional>
#include <stdexcept>
#include <cmath>
#include <cfloat>
#include <string>
#include "quickjs.h"
#include "CubismFramework.hpp"
#include "CubismModelSettingJson.hpp"
#include "Effect/CubismPose.hpp"
#include "Id/CubismIdManager.hpp"
#include "Math/CubismTargetPoint.hpp"
#include "Model/CubismModel.hpp"
#include "Model/CubismUserModel.hpp"
#include "Motion/CubismMotion.hpp"
#include "Physics/CubismPhysics.hpp"
#include "Rendering/OpenGL/CubismOffscreenManager_OpenGLES2.hpp"
#include "Rendering/OpenGL/CubismRenderer_OpenGLES2.hpp"

namespace {
using namespace Live2D::Cubism::Framework;
using namespace Live2D::Cubism::Framework::Rendering;
using namespace std;
using Data = string;
struct Point {
    double x, y;
};
const csmByte *Bytes(const Data &data) { return reinterpret_cast<const csmByte *>(data.data()); }
static AAssetManager *assets;
Data asset(string name) {
    auto f = AAssetManager_open(assets, name.c_str(), AASSET_MODE_BUFFER);
    if (!f)
        return {};
    Data data(static_cast<const char *>(AAsset_getBuffer(f)), AAsset_getLength(f));
    AAsset_close(f);
    return data;
}
csmByte *shader(const string path, csmSizeInt *size) {
    auto data = asset(path);
    *size = data.size();
    if (!*size)
        return nullptr;
    auto buf = new csmByte[*size + 1]();
    memcpy(buf, data.c_str(), *size);
    return buf;
}
class Allocator final : public ICubismAllocator {
    void *Allocate(csmSizeType size) override { return malloc(size); }
    void Deallocate(void *memory) override { free(memory); }
    void *AllocateAligned(csmSizeType size, csmUint32 alignment) override {
        void *memory = nullptr;
        return posix_memalign(&memory, std::max(size_t(alignment), sizeof(void *)), size) == 0 ? memory
                                                                                               : nullptr;
    }
    void DeallocateAligned(void *memory) override { free(memory); }
};

class Model final : public CubismUserModel {
  public:
    bool play(const Data &data, bool loop, float fadeIn, float fadeOut) {
        if (!data.size())
            return false;
        auto *motion = CubismMotion::Create(Bytes(data), static_cast<csmSizeInt>(data.size()), nullptr,
                                            nullptr, true);
        if (!motion)
            return false;
        motion->SetLoop(loop);
        motion->SetLoopFadeIn(false);
        if (fadeIn >= 0)
            motion->SetFadeInTime(fadeIn);
        if (fadeOut >= 0)
            motion->SetFadeOutTime(fadeOut);
        // The incoming clip owns the blend. Keeping a previous idle queued
        // would overwrite its source and delay completion of short reactions.
        _motionManager->StopAllMotions();
        _motionManager->SetReservePriority(3);
        _motionManager->StartMotionPriority(motion, true, 3);
        return true;
    }

    Point gaze() { return {_dragManager->GetX(), _dragManager->GetY()}; }

    bool finished() { return _motionManager->IsFinished(); }

    void startAmbient(const Data &data) {
        if (!data.size())
            return;
        auto *motion = CubismMotion::Create(Bytes(data), static_cast<csmSizeInt>(data.size()), nullptr,
                                            nullptr, true);
        if (!motion)
            return;
        motion->SetLoop(true);
        motion->SetLoopFadeIn(false);
        motion->SetFadeInTime(0);
        motion->SetFadeOutTime(0);
        ambient = std::make_unique<CubismMotionManager>();
        ambient->StartMotionPriority(motion, true, 1);
    }

    void bindParameters(const vector<int> &parameters, const vector<int> &parts, double duration) {
        fadeSource.clear();
        partOutputs.clear();
        fadeRemaining = duration;
        if (duration > 0) {
            for (int index : parameters) {
                int i = index;
                if (i >= 0 && i < _model->GetParameterCount())
                    fadeSource.emplace_back(i, 0);
            }
        }
        for (int index : parts) {
            int i = index;
            if (i >= 0 && i < _model->GetPartCount())
                partOutputs.emplace_back(i, _model->GetParameterIndex(_model->GetPartId(i)));
        }
        captureSource = true;
    }

    void advance(float delta, const function<void()> &beforeMotion,
                 const function<void()> &afterMotion) {
        _model->LoadParameters();
        beforeMotion();
        // Reusing the last blended frame as a source compounds the easing
        // every tick and makes a 0.5 s fade look like a snap at high FPS.
        if (fadeRemaining > 0) {
            for (auto &[index, value] : fadeSource) {
                if (captureSource)
                    value = _model->GetParameterValue(index);
                else
                    _model->SetParameterValue(index, value);
            }
            if (!captureSource)
                fadeRemaining -= delta;
        }
        captureSource = false;
        _motionManager->UpdateMotion(_model, delta);
        // This SDK writes PartOpacity tracks through virtual parameter IDs.
        for (auto [part, index] : partOutputs)
            _model->SetPartOpacity(part, _model->GetParameterValue(index));
        _model->SaveParameters();
        if (ambient)
            ambient->UpdateMotion(_model, delta);
        afterMotion();

        _dragManager->Update(delta / damping);
        float x = _dragManager->GetX();
        float y = _dragManager->GetY();
        // The look controller drives two axes only. AngleZ belongs to the
        // authored motion and must stay intact while looking around.
        addGaze(0, x * 30);
        addGaze(1, y * 30);
        addGaze(2, x * 10);
        addGaze(3, y * 10);
        addGaze(4, x);
        addGaze(5, y);
        if (_physics)
            _physics->Evaluate(_model, delta);
        if (_pose)
            _pose->UpdateParameters(_model, delta);
        _model->Update();
    }

    void bindGaze(float x, float y, float d) {
        const char *ids[] = {"ParamAngleX",     "ParamAngleY",   "ParamBodyAngleX",
                             "ParamBodyAngleY", "ParamEyeBallX", "ParamEyeBallY"};
        gainX = x;
        gainY = y;
        damping = d > 0 ? max(0.1f, d) : 1;
        for (int i = 0; i < 6; i++) {
            gazeIndices[i] = parameterIndex(ids[i]);
            lower[i] = -FLT_MAX;
            upper[i] = FLT_MAX;
        }
    }
    void range(int i, float a, float b) {
        if (i >= 0 && i < 6) {
            lower[i] = a;
            upper[i] = b;
        }
    }
    void aim(double x, double y) {
        SetDragging(std::clamp(x * gainX, -1.0, 1.0), std::clamp(y * gainY, -1.0, 1.0));
    }

    int parameterIndex(const char *name) {
        int index = _model->GetParameterIndex(CubismFramework::GetIdManager()->GetId(name));
        return index < _model->GetParameterCount() ? index : -1;
    }

  private:
    std::unique_ptr<CubismMotionManager> ambient;
    std::vector<std::pair<int, float>> fadeSource;
    std::vector<std::pair<int, int>> partOutputs;
    bool captureSource = false;
    double fadeRemaining = 0;
    int gazeIndices[6] = {};
    float gainX = 1, gainY = 1, damping = 1;
    float lower[6] = {}, upper[6] = {};
    void addGaze(int axis, float delta) {
        const int i = gazeIndices[axis];
        if (i < 0)
            return;
        float value = _model->GetParameterValue(i) + delta;
        if (lower[axis] <= upper[axis])
            value = std::clamp(value, lower[axis], upper[axis]);
        _model->SetParameterValue(i, value);
    }
};

bool ContainsTriangle(Point p, const csmFloat32 *v, int a, int b, int c) {
    // Projecting a mesh centre onto a shared edge and back through Cubism's
    // float matrices can put it just outside both triangles. Use double
    // precision and allow only the coordinate round-off on each edge.
    auto side = [v](int first, int second, Point point) {
        double x = v[first * 2], y = v[first * 2 + 1];
        return (v[second * 2] - x) * (point.y - y) - (v[second * 2 + 1] - y) * (point.x - x);
    };
    double area = side(a, b, Point{v[c * 2], v[c * 2 + 1]});
    if (fabs(area) < 1e-8)
        return false;
    const double tolerance = 4 * FLT_EPSILON * (1 + fabs(p.x) + fabs(p.y));
    auto inside = [&](int i, int j) {
        double margin = tolerance * (fabs(v[i * 2] - v[j * 2]) + fabs(v[i * 2 + 1] - v[j * 2 + 1]));
        return (area > 0 ? 1 : -1) * side(i, j, p) >= -margin;
    };
    return inside(a, b) && inside(b, c) && inside(c, a);
}

struct Runtime {
    JSRuntime *rt = JS_NewRuntime();
    JSContext *ctx;
    Runtime() {
        if (!rt)
            throw bad_alloc();
        JS_SetMaxStackSize(rt, 640 * 1024);
        JS_SetMemoryLimit(rt, 192u << 20);
        ctx = JS_NewContext(rt);
        if (!ctx) {
            JS_FreeRuntime(rt);
            throw bad_alloc();
        }
    }
    ~Runtime() {
        JS_FreeContext(ctx);
        JS_FreeRuntime(rt);
    }
    string str(JSValue v) {
        auto p = JS_ToCString(ctx, v);
        if (!p)
            return {};
        string s(p);
        JS_FreeCString(ctx, p);
        return s;
    }
    JSValue js(const string &s) { return JS_NewStringLen(ctx, s.data(), s.size()); }
    JSValue num(double n) { return JS_NewFloat64(ctx, n); }
    JSValue point(Point p) {
        auto obj = JS_NewObject(ctx);
        JS_SetPropertyStr(ctx, obj, "x", num(p.x));
        JS_SetPropertyStr(ctx, obj, "y", num(p.y));
        return obj;
    }
    vector<int> indices(JSValue array) {
        vector<int> out;
        auto length = JS_GetPropertyStr(ctx, array, "length");
        int n = 0;
        JS_ToInt32(ctx, &n, length);
        JS_FreeValue(ctx, length);
        for (int i = 0; i < n; i++) {
            auto x = JS_GetPropertyUint32(ctx, array, i);
            int value = -1;
            JS_ToInt32(ctx, &value, x);
            JS_FreeValue(ctx, x);
            out.push_back(value);
        }
        return out;
    }
    void check(JSValue value) {
        if (!JS_IsException(value))
            return;
        auto e = JS_GetException(ctx);
        string message = str(e);
        JS_FreeValue(ctx, e);
        __android_log_print(ANDROID_LOG_ERROR, "HELive", "Rules: %.160s", message.c_str());
        throw runtime_error("Live2D rules");
    }
    void eval(string name) {
        auto source = asset(name);
        auto v = JS_Eval(ctx, source.c_str(), source.size(), name.c_str(), JS_EVAL_TYPE_GLOBAL);
        check(v);
        JS_FreeValue(ctx, v);
    }
    JSValue call(const char *name, initializer_list<JSValue> args = {}) {
        auto obj = JS_GetGlobalObject(ctx);
        auto method = JS_GetPropertyStr(ctx, obj, name);
        vector<JSValue> params(args);
        auto v = JS_Call(ctx, method, obj, params.size(), params.data());
        for (auto item : params)
            JS_FreeValue(ctx, item);
        JS_FreeValue(ctx, method);
        JS_FreeValue(ctx, obj);
        check(v);
        return v;
    }
    bool invoke(const char *name, initializer_list<JSValue> args = {}) {
        auto value = call(name, args);
        bool ret = JS_ToBool(ctx, value) > 0;
        JS_FreeValue(ctx, value);
        // Match JavaScriptCore's microtask checkpoint after a native call.
        // Motion acceptance, listener notifications and idle changes await
        // a Promise even when nativePlay returns synchronously.
        JSContext *job = nullptr;
        while (JS_IsJobPending(rt)) {
            if (JS_ExecutePendingJob(rt, &job) < 0)
                throw runtime_error("interaction job failed");
        }
        return ret;
    }
};

struct Stage : Runtime {
    unique_ptr<Model> model;
    unique_ptr<CubismModelSettingJson> setting;
    unordered_map<string, Data> files;
    CubismModel *core = nullptr;
    CubismMatrix44 matrix;
    float w = 1, h = 1, root = 0, fx = 0, fy = 0, scale = 1;
    int width = 0, height = 0, head = -1;
    bool sensors = false;
    vector<pair<string, int>> zones;

    void viewport(int px, int py, float density, float zoom, float dx, float dy) {
        if (px != width || py != height) {
            width = px;
            height = py;
            model->SetRenderTargetSize(px, py);
        }
        w = px / density;
        h = py / density;
        float unit =
            root > 0 ? h * root / 750 : min(w / core->GetCanvasWidth(), h / core->GetCanvasHeight());
        float framing = root > 0 ? h * zoom / 750 : 0;
        matrix.LoadIdentity();
        matrix.Scale(2 * unit * zoom / w, 2 * unit * zoom / h);
        matrix.Translate(2 * (dx + fx * framing) / w, 2 * (-dy + fy * framing) / h);
        scale = 1920 / max(1.f, (root > 0 ? h : unit * core->GetCanvasHeight()) * zoom);
    }
    Point project(double x, double y) {
        return {(1 + matrix.TransformX(x)) * w / 2, (1 - matrix.TransformY(y)) * h / 2};
    }
    vector<string> hits(double x, double y) {
        Point p{matrix.InvertTransformX(2 * x / w - 1), matrix.InvertTransformY(1 - 2 * y / h)};
        vector<pair<int, int>> stack;
        for (int i = 0; i < zones.size(); i++) {
            int d = zones[i].second;
            auto v = core->GetDrawableVertices(d);
            auto idx = core->GetDrawableVertexIndices(d);
            for (int j = 0; j + 2 < core->GetDrawableVertexIndexCount(d); j += 3) {
                if (ContainsTriangle(p, v, idx[j], idx[j + 1], idx[j + 2])) {
                    stack.emplace_back(-core->GetRenderOrders()[d], i);
                    break;
                }
            }
        }
        sort(stack.begin(), stack.end());
        vector<string> out;
        for (auto [order, i] : stack)
            out.push_back(zones[i].first);
        return out;
    }
    JSValue center(const string &name, JSValue orders) {
        auto wins = [&](Point p) {
            if (p.x < 0 || p.x >= w || p.y < 0 || p.y >= h)
                return false;
            string ordinary, machine;
            int best = -1;
            for (auto &key : hits(p.x, p.y)) {
                auto rank = JS_GetPropertyStr(ctx, orders, key.c_str());
                int order = -1;
                if (JS_IsNumber(rank))
                    JS_ToInt32(ctx, &order, rank);
                JS_FreeValue(ctx, rank);
                if (order > best) {
                    best = order;
                    machine = key;
                }
                if (ordinary.empty() && (key.find("touch_drag") == 0) == (name.find("touch_drag") == 0))
                    ordinary = key;
            }
            return (machine.empty() ? ordinary : machine) == name;
        };
        for (auto &[key, d] : zones)
            if (key == name) {
                auto v = core->GetDrawableVertices(d);
                auto idx = core->GetDrawableVertexIndices(d);
                int count = core->GetDrawableVertexIndexCount(d);
                Point middle{};
                double sum = 0;
                for (int i = 0; i + 2 < count; i += 3) {
                    int a = 2 * idx[i], b = 2 * idx[i + 1], c = 2 * idx[i + 2];
                    double area = fabs((v[b] - v[a]) * (v[c + 1] - v[a + 1]) -
                                       (v[b + 1] - v[a + 1]) * (v[c] - v[a]));
                    middle.x += (v[a] + v[b] + v[c]) * area / 3;
                    middle.y += (v[a + 1] + v[b + 1] + v[c + 1]) * area / 3;
                    sum += area;
                }
                if (sum < 1e-8)
                    continue;
                Point p = project(middle.x / sum, middle.y / sum);
                if (wins(p))
                    return point(p);
                for (int i = 0, tries = 0; i + 2 < count && tries < 48; i += 3) {
                    Point tri[3], avg{};
                    for (int k = 0; k < 3; k++) {
                        int n = 2 * idx[i + k];
                        tri[k] = project(v[n], v[n + 1]);
                        avg.x += tri[k].x / 3;
                        avg.y += tri[k].y / 3;
                    }
                    for (int k = -1; k < 3; k++) {
                        Point s =
                            k < 0 ? avg
                                  : Point{.25 * avg.x + .75 * tri[k].x, .25 * avg.y + .75 * tri[k].y};
                        if (s.x < 0 || s.x > w || s.y < 0 || s.y > h)
                            continue;
                        tries++;
                        if (wins(s))
                            return point(s);
                    }
                }
            }
        return JS_NULL;
    }
    void aim(float x, float y, bool reset) {
        if (reset) {
            model->SetDragging(0, 0);
            return;
        }
        Point p{w / 2, h / 2};
        if (head >= 0 && core->GetDrawableVertexCount(head) > 0) {
            Point mid{};
            int size = core->GetDrawableVertexCount(head);
            auto v = core->GetDrawableVertices(head);
            for (int i = 0; i < size; i++) {
                mid.x += v[i * 2] / size;
                mid.y += v[i * 2 + 1] / size;
            }
            auto at = project(mid.x, mid.y);
            if (at.x >= 0 && at.x <= w && at.y >= 0 && at.y <= h)
                p = at;
        }
        double radius = max({120., min(w, h) * .35, hypot(x - p.x, y - p.y)});
        model->aim((x - p.x) / radius, (p.y - y) / radius);
    }
    static JSValue callback(JSContext *ctx, JSValueConst, int argc, JSValueConst *args, int op) {
        auto &s = *static_cast<Stage *>(JS_GetContextOpaque(ctx));
        auto c = s.core;
        auto n = [&](int i) {
            double x = 0;
            if (i < argc)
                JS_ToFloat64(ctx, &x, args[i]);
            return isfinite(x) ? x : 0.;
        };
        auto filename = [&]() { return s.str(args[0]); };
        switch (op) {
        case 0:
            return JS_NewBool(ctx, s.model->finished());
        case 1:
            return JS_NewBool(ctx,
                              s.model->play(s.files[filename()], JS_ToBool(ctx, args[1]), n(2), n(3)));
        case 2:
            s.model->bindParameters(s.indices(args[0]), s.indices(args[1]), n(2));
            break;
        case 3:
            return s.num(s.model->parameterIndex(filename().c_str()));
        case 4:
            return s.num(c->GetParameterCount());
        case 5:
        case 6:
        case 7: {
            int i = n(0);
            if (i < 0 || i >= c->GetParameterCount())
                return s.num(0);
            if (op == 5)
                return s.num(c->GetParameterDefaultValue(i));
            if (op == 6)
                return s.num(c->GetParameterValue(i));
            c->SetParameterValue(i, n(1));
            break;
        }
        case 8: {
            int i = c->GetPartIndex(CubismFramework::GetIdManager()->GetId(filename().c_str()));
            return s.num(i < c->GetPartCount() ? i : -1);
        }
        case 9:
            return s.num(c->GetPartCount());
        case 10:
        case 11: {
            int i = n(0);
            if (i < 0 || i >= c->GetPartCount())
                return s.num(0);
            if (op == 10)
                return s.num(c->GetPartOpacity(i));
            c->SetPartOpacity(i, n(1));
            break;
        }
        case 12: {
            auto it = s.files.find(filename());
            return it == s.files.end() ? JS_NULL : s.js(it->second);
        }
        case 13:
            return s.point(s.project(n(0), n(1)));
        case 14:
            return s.point(s.model->gaze());
        case 15:
            s.fx = n(0);
            s.fy = n(1);
            s.root = n(2);
            s.model->bindGaze(n(3), n(4), n(5));
            break;
        case 16:
            s.model->range(n(0), n(1), n(2));
            break;
        case 17: {
            auto arr = JS_NewArray(ctx);
            int i = 0;
            for (auto &key : s.hits(n(0), n(1)))
                JS_SetPropertyUint32(ctx, arr, i++, s.js(key));
            return arr;
        }
        case 18:
            s.aim(n(0), n(1), JS_ToBool(ctx, args[2]));
            break;
        case 19:
            return s.center(filename(), args[1]);
        }
        return JS_UNDEFINED;
    }
    void load(int w, int h, vector<jint> &texture) {
        model = make_unique<Model>();
        auto &json = files.at(":model");
        setting = make_unique<CubismModelSettingJson>(Bytes(json), json.size());
        auto &moc = files.at(":moc");
        model->LoadModel(Bytes(moc), moc.size(), true);
        core = model->GetModel();
        if (!core || texture.size() != setting->GetTextureCount())
            throw runtime_error("model");
        core->SaveParameters();
        for (int i = 0; i < setting->GetHitAreasCount(); i++) {
            int d = core->GetDrawableIndex(setting->GetHitAreaId(i));
            if (d < 0)
                continue;
            zones.emplace_back(setting->GetHitAreaName(i), d);
            if (zones.back().first == "touch_head")
                head = d;
        }
        files.erase(":moc");
        if (files.count(":physics")) {
            auto &data = files.at(":physics");
            model->LoadPhysics(Bytes(data), data.size());
        }
        if (files.count(":pose")) {
            auto &data = files.at(":pose");
            model->LoadPose(Bytes(data), data.size());
        }
        if (setting->GetMotionCount("effect") > 0)
            model->startAmbient(files[setting->GetMotionFileName("effect", 0)]);
        model->CreateRenderer(w, h);
        auto renderer = model->GetRenderer<CubismRenderer_OpenGLES2>();
        for (int i = 0; i < texture.size(); i++)
            renderer->BindTexture(i, texture[i]);
        renderer->IsPremultipliedAlpha(true);
        JS_SetContextOpaque(ctx, this);
        auto global = JS_GetGlobalObject(ctx);
        const char *names[] = {"MotionFinished",
                               "Play",
                               "Bind",
                               "ParameterIndex",
                               "ParameterCount",
                               "ParameterDefault",
                               "ParameterValue",
                               "SetParameter",
                               "PartIndex",
                               "PartCount",
                               "PartOpacity",
                               "SetPartOpacity",
                               "MotionJSON",
                               "Project",
                               "Gaze",
                               "Frame",
                               "Range",
                               "Hits",
                               "Aim",
                               "Center"};
        for (int i = 0; i < sizeof(names) / sizeof(*names); i++) {
            string key = string("native") + names[i];
            JS_SetPropertyStr(
                ctx, global, key.c_str(),
                JS_NewCFunctionMagic(ctx, callback, key.c_str(), 0, JS_CFUNC_generic_magic, i));
        }
        JS_FreeValue(ctx, global);
        eval("LiveAndroid.js");
        eval("Live2DInteractionEngine.js");
        eval("Live2DInteractionHost.js");
        invoke("configure", {js(json), js(files[":controller"]), js(files[":interaction"]),
                             js(files[":fades"]), js(files[":saved"])});
        sensors = invoke("start");
    }

    void draw(float dt) {
        if (dt > 0)
            model->advance(
                dt, [&] { invoke("before", {num(dt), num(w), num(h)}); }, [&] { invoke("after"); });
        auto renderer = model->GetRenderer<CubismRenderer_OpenGLES2>();
        auto off = CubismOffscreenManager_OpenGLES2::GetInstance();
        off->BeginFrameProcess();
        renderer->SetMvpMatrix(&matrix);
        renderer->DrawModel();
        off->EndFrameProcess();
        off->ReleaseStaleRenderTextures();
    }
};

void error(JNIEnv *env) {
    if (!env->ExceptionCheck())
        env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), "Live2D 互动载入失败");
}
void releaseGraphics() {
    CubismOffscreenManager_OpenGLES2::ReleaseInstance();
    CubismRenderer::StaticRelease();
}
} // namespace
#define NATIVE(type, name) extern "C" JNIEXPORT type JNICALL Java_com_hemanager_viewer_Live_##name
NATIVE(jlong, create)(JNIEnv *env, jclass, jobject manager, jobjectArray keys, jobjectArray values,
                      jintArray ids, jint w, jint h) {
    try {
        assets = AAssetManager_fromJava(env, manager);
        static Allocator allocator;
        static CubismFramework::Option option{};
        if (!CubismFramework::IsInitialized()) {
            option.LoggingLevel = CubismFramework::Option::LogLevel_Off;
            option.LoadFileFunction = shader;
            option.ReleaseBytesFunction = [](csmByte *bytes) { delete[] bytes; };
            CubismFramework::StartUp(&allocator, &option);
            CubismFramework::Initialize();
        }
        auto stage = make_unique<Stage>();
        for (int i = 0; i < env->GetArrayLength(keys); i++) {
            auto key = static_cast<jstring>(env->GetObjectArrayElement(keys, i));
            auto data = static_cast<jbyteArray>(env->GetObjectArrayElement(values, i));
            auto name = env->GetStringUTFChars(key, nullptr);
            if (!name)
                throw bad_alloc();
            auto &s = stage->files[name];
            env->ReleaseStringUTFChars(key, name);
            s.resize(env->GetArrayLength(data));
            env->GetByteArrayRegion(data, 0, s.size(), reinterpret_cast<jbyte *>(s.data()));
            env->DeleteLocalRef(key);
            env->DeleteLocalRef(data);
        }
        vector<jint> texture(env->GetArrayLength(ids));
        env->GetIntArrayRegion(ids, 0, texture.size(), texture.data());
        stage->load(w, h, texture);
        return reinterpret_cast<jlong>(stage.release());
    } catch (...) {
        releaseGraphics();
        error(env);
        return 0;
    }
}
NATIVE(jbyteArray, draw)(JNIEnv *env, jclass, jlong id, jfloat delta, jint w, jint h, jfloat density,
                         jfloat zoom, jfloat dx, jfloat dy, jboolean update, jboolean hints) {
    auto &s = *reinterpret_cast<Stage *>(id);
    try {
        s.viewport(w, h, density, zoom, dx, dy);
        s.draw(delta);
        if (!update)
            return nullptr;
        auto result = s.call("snapshot", {JS_NewBool(s.ctx, hints)});
        string out = s.str(result);
        JS_FreeValue(s.ctx, result);
        auto data = env->NewByteArray(out.size());
        if (data)
            env->SetByteArrayRegion(data, 0, out.size(), reinterpret_cast<const jbyte *>(out.data()));
        return data;
    } catch (...) {
        error(env);
        return nullptr;
    }
}
NATIVE(jboolean, touch)(JNIEnv *env, jclass, jlong id, jint phase, jfloat x, jfloat y, jfloat distance) {
    auto &s = *reinterpret_cast<Stage *>(id);
    try {
        return s.invoke("input", {s.num(phase), s.num(x), s.num(y), s.num(s.scale), s.num(distance)});
    } catch (...) {
        error(env);
        return false;
    }
}
NATIVE(jboolean, sensors)(JNIEnv *env, jclass, jlong id, jboolean enabled, jfloat x, jfloat y,
                          jfloat z) {
    auto &s = *reinterpret_cast<Stage *>(id);
    try {
        if (s.sensors)
            s.invoke("gyro", {JS_NewBool(s.ctx, enabled), s.num(x), s.num(y), s.num(z)});
    } catch (...) {
        error(env);
    }
    return s.sensors;
}
NATIVE(void, destroy)(JNIEnv *, jclass, jlong id) {
    delete reinterpret_cast<Stage *>(id);
    releaseGraphics();
}
