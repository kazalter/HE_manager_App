// node --test viewer/src/test/js/interaction.test.mjs
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import vm from 'node:vm'

const asset = name => readFileSync(new URL('../../main/assets/' + name + '.js', import.meta.url), 'utf8')
function controller(entries, play = () => true) {
  const clock = { time: 0 }
  const storage = new Map()
  const context = vm.createContext({
    performance: { now: () => clock.time },
    localStorage: { getItem: key => storage.get(key), setItem: (key, value) => storage.set(key, value) },
  })
  const Controller = vm.runInContext(asset('Live2DInteractionEngine') + '\nDragOrchestrator', context)
  const model = { internalModel: { settings: {}, coreModel: { getParameterIndex: () => -1 } } }
  const engine = new Controller(model, { skin_id: 1, entries }, play)
  const step = seconds => {
    clock.time += seconds * 1000
    engine.step(seconds)
  }
  return { engine, machine: engine.machines[0], storage, step }
}

const axis = { id: 7, draw_able_name: 'Handle', parameter: 'x', range: [0, 1], offset_x: 100, revert: -1 }
const at = (x, y = 0) => ({ x, y })

test('release-only drag commits the final sample before snap, storage and re-grab', () => {
  const { engine, machine, storage, step } = controller([{ ...axis, parts_data: { parts: [0, 0.5, 1] } }])
  engine.onDown('handle', at(0))
  engine.onUp('', at(83))
  step(1/60)
  assert.equal(machine.parameterValue, 1)
  assert.equal(storage.get('l2d_1_7'), '1')
  engine.onDown('handle', at(120))
  step(1/60)
  assert.equal(machine.parameterValue, 1)
  engine.onMove(at(110))
  step(1/60)
  engine.onUp('', at(70))
  step(1/60)
  assert.equal(machine.parameterValue, 0.5)
})

test('vertical movement is inverted, clamped and springs back at each frame rate', () => {
  for (const fps of [30, 60, 120]) {
    const { engine, machine, step } = controller([{ ...axis, offset_x: 0, offset_y: 100, revert: 150 }])
    engine.onDown('handle', at(0))
    engine.onMove(at(0, 80))
    step(1/fps)
    assert.equal(machine.parameterValue, 0)
    engine.onUp('', at(0, -200))
    step(1/fps)
    assert.equal(machine.parameterValue, 1)
    for (let i = 0; i < fps / 4; ++i) step(1/fps)
    assert.equal(machine.parameterValue, 0)
  }
})

test('dial uses the screen coordinate on lift even with a scaled controller', () => {
  const { engine, machine, step } = controller([{ ...axis, offset_x: 0, offset_circle: { pos: [0, 0] } }])
  engine.getCircleCenter = () => at(50, 50)
  engine.onDown('handle', at(150, 30), at(50, 10))
  engine.onUp('', at(240, 150), at(80, 50))
  step(1/60)
  assert.equal(machine.parameterValue, 0.25)
})

test('cancel releases the click lock and a later accepted click changes the idle branch', async () => {
  const plays = []
  const { engine, step } = controller([{
    id: 9, draw_able_name: 'Switch', action_trigger: { type: 2, action: 'open' },
    action_trigger_active: { idle: 4, enable: ['close'] },
  }], name => { plays.push(name); return true })
  engine.onDown('switch', at(0))
  engine.onCancel()
  step(0.2)
  assert.deepEqual(plays, [])
  assert.equal(engine.machineAble, false)
  engine.onDown('switch', at(0))
  engine.onUp('', at(1))
  step(0.09)
  assert.deepEqual(plays, [])
  step(0.02)
  await new Promise(resolve => setImmediate(resolve))
  assert.deepEqual(plays, ['open'])
  assert.equal(engine.idleIndex, 4)
  assert.equal(engine.checkEnablePlay('open'), false)
  assert.equal(engine.checkEnablePlay('close'), true)
})

test('an action-locked handle is unavailable until the motion finishes', () => {
  const { engine } = controller([{ ...axis, ignore_action: 1 }])
  engine.noteMotionStart('busy', false)
  assert.equal(engine.zoneInteractable('handle'), false)
  engine.noteMotionFinish()
  assert.equal(engine.zoneInteractable('handle'), true)
})
