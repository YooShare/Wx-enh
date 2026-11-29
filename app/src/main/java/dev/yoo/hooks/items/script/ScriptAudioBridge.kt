package dev.yoo.hooks.items.script

import dev.yoo.media.AudioTransformBridge

class ScriptAudioBridge internal constructor(
    bridge: ScriptPluginBridge
) : AudioTransformBridge({ message -> bridge.log(message) })
