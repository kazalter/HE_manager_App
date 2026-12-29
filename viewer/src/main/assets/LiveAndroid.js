// QuickJS has no I/O primitives. Only motions from this model and bundled rules are visible.
let nativeTime = 0, scene, pendingCue = "", saved = {}, dirty = false, config = {}
const console = {warn() {}, log() {}}, performance = {now: () => nativeTime}
const localStorage = {
  getItem: key => saved[key] ?? null,
  setItem(key, value) { saved[key] = value; dirty = true }
}
function fetch(file) {
  const data = nativeMotionJSON(file)
  return Promise.resolve({ok: !!data, json: () => JSON.parse(data)})
}
function nativeCue(name) { pendingCue = name }
function configure(model, controller, rules, fades, storage) {
  saved = JSON.parse(storage)
  config = controller ? JSON.parse(controller) : {}
  scene = makeLive2DInteraction(model, controller, rules, fades)
  const rates = config.l2d_drag_rate ?? []
  nativeFrame(...(config.live2d_offset ?? [0,0,0,0]).slice(0, 2),
    config.live2d_offset?.length >= 2 ? config.live2d_offset[3] ?? 52 : 0,
    rates[0] ?? 1, rates[1] ?? 1, rates[2] ?? 1)
  const axes = ["ParamAngleX","ParamAngleY","ParamBodyAngleX","ParamBodyAngleY","ParamEyeBallX","ParamEyeBallY"]
  axes.forEach((name, axis) => {
    const range = config.l2d_para_range?.[name]
    if (range?.length >= 2) nativeRange(axis, range[0], range[1])
  })
}
function start() {
  if (!scene.ready()) throw Error('Motion metadata unavailable')
  if (!scene.start()) throw Error("Unable to start idle motion")
  return scene.hasGyro()
}
function before(delta, w, h) {
  scene.viewport(w, h)
  scene.tick(delta)
  scene.beforeMotion()
}
function after() { scene.afterMotion() }
function input(phase, x, y, scale, distance) {
  if (phase === 3) { scene.cancel(); nativeAim(0,0,true); return false }
  if (phase === 1) {
    const suppress = scene.move(x*scale,y*scale,x,y)
    if (suppress || distance > 3) nativeAim(x,y,suppress)
    return false
  }
  const hits = nativeHits(x,y)
  if (phase === 0) scene.down(hits,x*scale,y*scale,x,y)
  else {
    nativeAim(0,0,true)
    scene.up(hits,x*scale,y*scale,distance >= 10,x,y)
  }
  return hits.length > 0
}
function gyro(on,x,y,z) { scene.gyro(on,x,y,z) }
function snapshot(markers) {
  const points = []
  if (markers) {
    const enabled = scene.markers(), orders = scene.zoneOrders(), gates = scene.gates()
    for (const [name,kind] of Object.entries(enabled)) {
      const center = nativeCenter(name,orders)
      if (center) points.push([center.x, center.y, kind, gates[name] ?? []])
    }
  }
  const data = JSON.stringify({points, cue:pendingCue, clip:scene.clip(), saved:dirty?saved:undefined})
  pendingCue = ""
  dirty = false
  return data
}
