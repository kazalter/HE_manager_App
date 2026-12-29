function makeLive2DInteraction(modelJSON, controller, interaction, fades) {
  const settings = JSON.parse(modelJSON)
  const motions = settings.FileReferences.Motions ?? {}
  const idle = Object.keys(motions).find(group => group.toLowerCase() === 'idle')
  const listeners = {}
  const manager = {
    groups: { idle },
    get playing() { return !nativeMotionFinished() },
    on(event, fn) { (listeners[event] ??= []).push(fn) },
  }
  const emit = (event, ...args) => (listeners[event] ?? []).forEach(fn => fn(...args))
  const core = {
    getParameterIndex: nativeParameterIndex,
    getParameterCount: nativeParameterCount,
    getParameterDefaultValue: nativeParameterDefault,
    getParameterValueByIndex: nativeParameterValue,
    setParameterValueByIndex: nativeSetParameter,
    getParameterValueById: name => nativeParameterValue(nativeParameterIndex(name)),
    setParameterValueById: (name, value) => nativeSetParameter(nativeParameterIndex(name), value),
    getPartIndex: nativePartIndex,
    getPartCount: nativePartCount,
    getPartOpacityByIndex: nativePartOpacity,
    setPartOpacityByIndex: nativeSetPartOpacity,
  }
  let current = null
  let reset = null
  let orchestrator = null
  const clipName = file => file.split('/').pop().replace(/\.motion3\.json$/, '')
  const config = controller ? JSON.parse(controller) : null
  const transitions = fades ? JSON.parse(fades) : null
  const model = {
    elapsedTime: 0,
    internalModel: {
      coreModel: core, settings: { motions }, motionManager: manager,
      hitAreas: Object.fromEntries((settings.HitAreas ?? []).map((area, index) => [area.Name, { index }])),
    },
    motion: (group, index = 0) => play(group, index),
  }
  const runtime = new InteractionRuntime(model, interaction ? JSON.parse(interaction) : null)
  let ready = false
  runtime.attachMotions('model3.json').then(() => { ready = true })

  function play(group, index = 0, first = false) {
    const definition = motions[group]?.[index]
    if (!definition) return false
    const looping = group === idle
    if (looping && current?.group === group && current?.index === index && manager.playing) return false
    const clip = clipName(definition.File)
    const fade = first ? 0 : transitions?.transitions?.[clip] ?? transitions?.default ?? definition.FadeInTime ?? 0.3
    if (!nativePlay(definition.File, looping, fade, definition.FadeOutTime ?? 0)) return false
    nativeBind(Array.from(runtime.drivenIdxOf(clip) ?? []), Array.from(runtime.drivenPartIdxOf(clip) ?? []), fade)
    current = { group, index, clip }
    if (!looping) nativeCue(clip)
    emit('motionStart', group, index)
    // Touch callbacks can start a clip outside the frame. Capture the
    // source after LoadParameters, before either the new curve or physics.
    reset = { fade, clip }
    return true
  }

  function idleMotion(first = false) {
    if (!idle) return false
    const wanted = orchestrator?.idleClipFor(orchestrator.idleIndex) ?? 'idle'
    const index = motions[idle].findIndex(def => clipName(def.File) === wanted)
    return play(idle, Math.max(0, index), first)
  }

  function controllerAction(name) {
    if (!orchestrator.checkEnablePlay(name)) return false
    if (name === 'idle' || name === idle) return idleMotion()
    if (motions[name]) {
      const index = motions[name].findIndex(def => clipName(def.File) === name)
      return play(name, Math.max(0, index))
    }
    for (const [group, definitions] of Object.entries(motions)) {
      const index = definitions.findIndex(def => clipName(def.File) === name)
      if (index >= 0) return play(group, index)
    }
    return false
  }

  let width = 1, height = 1
  if (config?.entries?.length) {
    orchestrator = new DragOrchestrator(model, config, controllerAction, runtime.interaction?.animator)
    orchestrator.getCircleCenter = pos => Array.isArray(pos) && pos.length >= 2
      ? nativeProject(pos[0], pos[1], width, height) : null
    orchestrator.readReactPos = nativeGaze
    orchestrator.clipDurationOf = clip => runtime.interaction?.clips?.[clip]?.duration
    runtime.checkEnable = name => orchestrator.checkEnablePlay(name)
    manager.on('motionStart', (group, index) => orchestrator.noteMotionStart(runtime.clipOf(group, index), group === idle))
    manager.on('motionFinish', () => orchestrator.noteMotionFinish())
    orchestrator.resetAll()
  }
  // On a single-idle model without a controller, an always-off idle
  // layer that every basic reaction turns on cannot be a prerequisite.
  // Keep any switch that a clip can actually enable, and all branch gates.
  const taps = Object.keys(model.internalModel.hitAreas)
  const clips = runtime.interaction?.clips
  if (!orchestrator && clips && motions[idle]?.length === 1 && taps.length >= 2 &&
      taps.every(name => ['touch_head', 'touch_body', 'touch_special'].includes(name) &&
        motions[name]?.length === 1 && clipName(motions[name][0].File) === name)) {
    const base = clips[clipName(motions[idle][0].File)]?.state ?? {}
    for (const pid of runtime.gatedPids) {
      if (base[pid]?.[0] !== 0 || base[pid]?.[1] !== 0) continue
      const shared = taps.every(name => clips[name]?.state?.[pid]?.[0] === 1 && clips[name].state[pid][1] === 1)
      if (shared && !Object.values(clips).some(c => c.state?.[pid]?.[0] === 0 && c.state[pid][1] === 1)) {
        runtime.gatedPids.delete(pid)
      }
    }
  }
  runtime.resetParameters()

  function zone(hits) {
    let winner = '', best = -1
    for (const hit of hits) {
      const order = orchestrator?.zoneOrder(hit) ?? -1
      if (order > best) { best = order; winner = hit }
    }
    return winner
  }

  let consumedPress = false
  return {
    ready() { return ready },
    start() { return idleMotion(true) },
    clip() { return current?.clip ?? '' },
    zoneOrders() {
      const result = {}
      if (orchestrator) for (const name of Object.keys(model.internalModel.hitAreas)) {
        const order = orchestrator.zoneOrder(name)
        if (order >= 0) result[name] = order
      }
      return result
    },
    route(hits, dragged) {
      if (orchestrator?.ignoreDrag) return ''
      return zone(hits) || runtime.firstVisibleHit(hits, dragged ? 'drag' : 'tap')
    },
    gates() {
      const result = {}
      for (const g of orchestrator?.gateInfo() ?? []) {
        if (!(g.hi > g.lo) || !Number.isFinite(g.value)) continue
        const key = Object.keys(model.internalModel.hitAreas).find(n => zoneKey(n) === zoneKey(g.zone))
        if (key) {
          const scale = v => Math.min(1, Math.max(0, (v-g.lo)/(g.hi-g.lo)))
          result[key] = [scale(g.value), ...g.bands.slice(1).map(b => scale(b.lo))]
        }
      }
      return result
    },
    markers() {
      const result = {}
      if (orchestrator?.ignoreDrag) return result
      for (const name of Object.keys(model.internalModel.hitAreas)) {
        const machine = (orchestrator?.zoneOrder(name) ?? -1) >= 0
        if (machine ? orchestrator.zoneInteractable(name) : runtime.resolveHitMotion(name)) {
          const types = machine ? orchestrator.machinesForZone(name).map(m => m.actionTrigger?.type) : []
          result[name] = types.some(t => t === 3 || t === 8) ? 'hold'
            : types.some(t => t === 1 || t === 4) ? 'dragHold'
            : types.some(t => [2, 6, 9, 11, 15].includes(t)) ? 'tap'
            : name.startsWith('touch_drag') || machine ? 'drag' : 'tap'
        }
      }
      return result
    },
    viewport(w, h) { width = w; height = h },
    hasGyro() { return !!orchestrator?.hasGyro },
    gyro(enabled, x, y, z) { orchestrator?.setGyro(enabled, { x, y, z }) },
    down(hits, x, y, sx = x, sy = y) {
      if (orchestrator?.ignoreDrag) return
      const hit = zone(hits)
      consumedPress = !!(hit && orchestrator?.onDown(hit, { x, y }, { x: sx, y: sy }))
    },
    move(x, y, sx = x, sy = y) {
      if (orchestrator?.ignoreDrag) return true
      orchestrator?.onMove({ x, y }, { x: sx, y: sy })
      return !!orchestrator?.shouldIgnoreGaze()
    },
    up(hits, x, y, dragged, sx = x, sy = y) {
      if (orchestrator?.ignoreDrag) return
      if (consumedPress) {
        consumedPress = false
        orchestrator?.onUp('', { x, y }, { x: sx, y: sy })
        return
      }
      const hit = zone(hits)
      if (hit && orchestrator?.onUp(hit, { x, y }, { x: sx, y: sy })) return
      const name = this.route(hits, dragged)
      if (name) runtime.playHitMotion(name)
    },
    cancel() {
      consumedPress = false
      orchestrator?.onCancel()
    },
    tick(delta) {
      model.elapsedTime += delta * 1000
      nativeTime = model.elapsedTime
      orchestrator?.step(delta)
    },
    beforeMotion() {
      if (reset) {
        runtime.beginSmoothReset(reset.fade, reset.clip)
        reset = null
      }
      runtime.applySmoothReset()
    },
    afterMotion() {
      orchestrator?.applyLayer(core)
      if (current && nativeMotionFinished()) {
        current = null
        emit('motionFinish')
        if (!current) idleMotion()
      }
    },
  }
}
