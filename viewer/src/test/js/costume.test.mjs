import { test } from 'node:test'
import assert from 'node:assert/strict'
import { createRequire } from 'node:module'
const { skillTimeline, sampleSkill } = createRequire(import.meta.url)('../../main/assets/Costume/player.js')

function model() {
    const animations = ['idle','cut_1','cut_2'].map(name => ({name, duration: 2}))
    let current
    return {
        skeleton: { data: { animations, findAnimation: name => animations.find(a => a.name === name) }, setToSetupPose() {} },
        animationState: { getCurrent: () => current, setAnimation: (_, name, loop) => (current = { animation: { name }, loop }) }
    }
}

test('skills sample only track zero, honor speed and support reverse seeks', () => {
    const player = model()
    const clip = { name:'cut_1', start:0, duration:1, clipIn:0, speed:1, loop:false }
    const second = { ...clip, name:'cut_2', start:1, speed:2, clipIn:0.2 }
    const timeline = skillTimeline(player,{ tracks:[
        {trackIndex:1, clips:[{...clip, name:'absent'}]}, {trackIndex:0, clips:[second,clip]}
    ]})
    assert.equal(timeline.matched,true)
    sampleSkill(player,timeline,1.5)
    assert.equal(player.animationState.getCurrent().trackTime,1.2)
    sampleSkill(player,timeline,0.5)
    assert.equal(player.animationState.getCurrent().animation.name,'cut_1')
})

test('missing timelines chain cut clips without the idle', () => {
    const timeline = skillTimeline(model(), null)
    assert.equal(timeline.matched,false)
    assert.equal(timeline.duration,4)
    assert.deepEqual(timeline.clips.map(c => c.name),['cut_1','cut_2'])
})
