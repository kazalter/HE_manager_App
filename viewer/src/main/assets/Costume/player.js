// Timeline sampling shared with HE Manager frontend/src/bd2/skillTimeline.ts
"use strict";
function skillTimeline(player, input) {
    const item = input;
    const clips = Array.isArray(item?.tracks)
        ? item.tracks.filter(track => track.trackIndex === 0 && Array.isArray(track.clips))
            .flatMap(track => track.clips ?? []).filter(clip => typeof clip?.name === 'string' && Number.isFinite(clip.start) && clip.start >= 0
            && Number.isFinite(clip.duration) && clip.duration > 0
            && Number.isFinite(clip.clipIn) && Number.isFinite(clip.speed) && clip.speed > 0).sort((a, b) => a.start - b.start)
        : [];
    if (clips.length && clips.every(clip => player.skeleton.data.findAnimation(clip.name))) {
        const end = Math.max(...clips.map(clip => clip.start + clip.duration));
        return { clips, duration: Math.max(item?.duration || 0, end), matched: true };
    }
    // Legacy assets can have only raw Spine tracks. Present their authored cut
    // clips sequentially and leave loops/FX available in the clip picker.
    const animations = player.skeleton.data.animations;
    const cuts = animations.filter(animation => /(?:^cut(?:_|\d|$)|(?:^|_)cut(?:_|\d|$))/i.test(animation.name));
    let start = 0;
    const sequence = cuts.length ? cuts : animations.slice(0, 1);
    const fallback = sequence.filter(animation => animation.duration > 0).map(animation => {
        const clip = { name: animation.name, start, duration: animation.duration, clipIn: 0, speed: 1, loop: false };
        start += clip.duration;
        return clip;
    });
    return { matched: false, duration: start, clips: fallback };
}
function sampleSkill(player, timeline, time) {
    let index = timeline.clips.length - 1;
    while (index > 0 && timeline.clips[index].start > time + 0.000001)
        index--;
    const clip = timeline.clips[index];
    if (!clip)
        return;
    const state = player.animationState;
    let entry = state.getCurrent(0);
    if (entry?.animation?.name !== clip.name || entry.loop !== clip.loop) {
        player.skeleton.setToSetupPose();
        entry = state.setAnimation(0, clip.name, clip.loop);
    }
    const offset = Math.min(clip.duration, Math.max(0, time - clip.start));
    entry.trackTime = clip.clipIn + offset * clip.speed;
    entry.timeScale = 0;
}

function mount(config) {
    const el = id => document.getElementById(id);
    const stage = el('stage'), bar = el('bar'), menu = el('clips'), seek = el('seek');
    let player, seq, elapsed = 0, playing = true, first = true, ended = false;
    let zoom = 1, x = 0, y = 0, scale = 1;
    const idle = config.aliases?.idle || 'idle', motion = config.aliases?.motion || 'motion';
    const auto = () => seq && !menu.value;
    const play = value => {
        playing = value;
        if (playing && !document.hidden) player.play(); else player.pause();
        el('play').textContent = value ? '暂停' : '播放';
    };
    function select() {
        player.animationState.clearTracks();
        player.skeleton.setToSetupPose();
        elapsed = 0;
        ended = false;
        seek.hidden = !auto();
        if (auto()) {
            seek.value = 0;
            player.setViewport(seq.clips[0].name);
            sampleSkill(player, seq, 0);
        } else if (menu.value) player.setAnimation(menu.value, true);
        play(true);
    }
    let timer;
    function reveal() {
        clearTimeout(timer);
        bar.hidden = false;
        timer = setTimeout(() => {
            if (playing && !pointers.size && !bar.matches(':focus-within')) bar.hidden = true;
        }, 6000);
    }
    bar.onpointerdown = reveal;
    bar.onfocusout = reveal;
    function interact() {
        if (!el('motion').hidden) {
            reveal();
            menu.value = idle;
            player.setAnimation(motion, false);
            player.addAnimation(idle, true, 0);
            play(true);
        } else if (bar.hidden) reveal();
        else bar.hidden = true;
    }
    function ready(p) {
        player = p;
        const data = p.skeleton.data;
        if (config.skill) {
            seq = skillTimeline(p, config.timeline);
            if (!seq.clips.length || (config.strict && !seq.matched)) throw Error('timeline');
            menu.add(new Option('完整演出', ''));
            seek.max = seq.duration;
        }
        const names = seq && config.strict ? [...new Set(seq.clips.map(c => c.name))] :
            data.animations.map(a => a.name).filter(name => {
                const alias = config.aliases?.[name.replace(/_v\d+$/, '')];
                return !alias || alias === name;
            });
        for (const name of names) menu.add(new Option(name, name));
        if (!seq && names.includes(idle)) menu.value = idle;
        menu.hidden = !menu.length;
        el('motion').hidden = !!seq || !names.includes(motion) || !names.includes(idle);
        select();
    }
    menu.onchange = select;
    el('motion').onclick = interact;
    el('replay').onclick = select;
    el('play').onclick = () => ended ? select() : play(!playing);
    el('reset').onclick = () => { zoom = 1; x = y = 0; };
    seek.oninput = () => {
        elapsed = Number(seek.value);
        ended = false;
        sampleSkill(player, seq, elapsed);
        player.animationState.apply(player.skeleton);
        if (spine.Physics) player.skeleton.updateWorldTransform(spine.Physics.update);
        else player.skeleton.updateWorldTransform();
    };
    document.onvisibilitychange = () => { if (player) play(playing); };
    const pointers = new Map();
    let tap = false, startX, startY;
    function span() {
        const [a,b] = pointers.values();
        return Math.hypot(a.clientX-b.clientX, a.clientY-b.clientY);
    }
    stage.onpointerdown = e => {
        stage.setPointerCapture(e.pointerId);
        pointers.set(e.pointerId, e);
        startX = e.clientX; startY = e.clientY;
        tap = pointers.size === 1;
    };
    stage.onpointermove = e => {
        const previous = pointers.get(e.pointerId);
        if (!previous) return;
        const old = pointers.size === 2 ? span() : 0;
        pointers.set(e.pointerId, e);
        if (Math.hypot(e.clientX-startX, e.clientY-startY) > 6) tap = false;
        if (old > 0) zoom = Math.max(.4, Math.min(8, zoom * span() / old));
        if (!tap) {
            x -= (e.clientX-previous.clientX)*scale/pointers.size;
            y += (e.clientY-previous.clientY)*scale/pointers.size;
        }
    };
    stage.onpointercancel = e => { pointers.delete(e.pointerId); tap = false; };
    stage.onpointerup = e => {
        pointers.delete(e.pointerId);
        if (tap && player) interact();
        tap = false;
    };
    const fail = () => { document.title = 'failed'; };
    window.onerror = fail;
    window.onunhandledrejection = fail;
    const opts = {
        ...(config.json ? {jsonUrl:'model.json'} : {binaryUrl:'model.skel'}),
        atlasUrl:'model.atlas', showControls:false, showLoading:false, interactive:false,
        backgroundColor:'0b111bff', defaultMix:0, premultipliedAlpha:config.pma,
        viewport:{padLeft:'7%',padRight:'7%',padTop:'7%',padBottom:'7%',transitionTime:0},
        success:ready, error:fail,
        frame(p, delta) {
            if (!auto() || !playing) return;
            elapsed = Math.min(seq.duration, elapsed + delta);
            sampleSkill(p, seq, elapsed);
            seek.value = elapsed;
        },
        update(p) {
            const camera = p.sceneRenderer.camera;
            camera.zoom /= zoom;
            camera.position.x += x; camera.position.y += y;
            scale = camera.zoom * p.canvas.width / p.canvas.clientWidth;
        },
        draw() {
            if (!player) return;
            if (first) { first = false; reveal(); document.title = 'ready'; }
            if (auto() && playing && elapsed >= seq.duration) {
                ended = true;
                play(false);
                bar.hidden = false;
            }
        }
    };
    new spine.SpinePlayer(stage, opts);
}

if (typeof module !== 'undefined') module.exports = { skillTimeline, sampleSkill };
else mount(window.costume);
