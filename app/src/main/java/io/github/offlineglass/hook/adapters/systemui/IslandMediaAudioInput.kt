package io.github.offlineglass.hook.adapters.systemui

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.os.Process
import android.os.UserHandle
import java.lang.reflect.Method
import org.lsposed.hiddenapibypass.HiddenApiBypass

/** Duplicates one app's media stream to a loopback sink. The normal render route stays enabled. */
internal class IslandMediaAudioInput private constructor(
    private val manager: AudioManager,
    private val policy: Any,
    private val unregister: Method,
    private val record: AudioRecord,
) {
    private val analyzer = IslandPcmBands(record.sampleRate, record.channelCount)
    private val samples = ShortArray(record.sampleRate / 25 * record.channelCount)

    private fun readSamples(): Int {
        val count = record.read(samples, 0, samples.size, AudioRecord.READ_NON_BLOCKING)
        check(count >= 0) { "AudioRecord.read returned $count" }
        return count
    }

    fun read(): FloatArray? = readSamples().takeIf { it >= 2 }?.let { analyzer.read(samples, it) }

    fun discard() = readSamples() >= 2

    fun close() {
        try {
            runCatching { record.stop() }
            record.release()
        } finally {
            unregister.invoke(manager, policy)
        }
    }

    companion object {
        private const val ROUTING = "android.permission.MODIFY_AUDIO_ROUTING"
        private const val CAPTURE_AUDIO = "android.permission.CAPTURE_AUDIO_OUTPUT"
        private const val CAPTURE_MEDIA = "android.permission.CAPTURE_MEDIA_OUTPUT"
        private val contract by lazy { PolicyContract() }

        fun open(context: Context, manager: AudioManager, packageName: String, userId: Int): IslandMediaAudioInput {
            check(context.checkSelfPermission(ROUTING) == PackageManager.PERMISSION_GRANTED) {
                "SystemUI MODIFY_AUDIO_ROUTING unavailable"
            }
            val ownUser = Process.myUserHandle()
            check(UserHandle::class.java.getMethod("getIdentifier").invoke(ownUser) == userId) {
                "media belongs to a different Android user"
            }
            val packages = context.packageManager
            val uid = packages.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0)).uid
            check(uid != Process.myUid() && UserHandle.getUserHandleForUid(uid) == ownUser &&
                packages.getPackagesForUid(uid)?.singleOrNull() == packageName) { "media UID is not uniquely owned" }
            val systemCapture = context.checkSelfPermission(CAPTURE_AUDIO) == PackageManager.PERMISSION_GRANTED ||
                context.checkSelfPermission(CAPTURE_MEDIA) == PackageManager.PERMISSION_GRANTED
            return contract.open(context, manager, uid, systemCapture)
        }
    }

    private class PolicyContract {
        private val rule = platform("AudioMixingRule")
        private val ruleBuilder = builder(rule)
        private val addRule = api(ruleBuilder, "addMixRule", ruleBuilder, Int::class.javaPrimitiveType!!, Any::class.java)
        private val allowSystemCapture = runCatching {
            api(ruleBuilder, "allowPrivilegedPlaybackCapture", ruleBuilder, Boolean::class.javaPrimitiveType!!)
        }.getOrNull() ?: runCatching {
            HiddenApiBypass.getDeclaredMethods(ruleBuilder).filterIsInstance<Method>().singleOrNull {
                it.name == "allowPrivilegedPlaybackCapture" && it.returnType == ruleBuilder &&
                    it.parameterTypes.contentEquals(arrayOf(Boolean::class.javaPrimitiveType))
            }
        }.getOrNull()
        private val buildRule = api(ruleBuilder, "build", rule)
        private val matchUsage = rule.getField("RULE_MATCH_ATTRIBUTE_USAGE").getInt(null)
        private val matchUid = rule.getField("RULE_MATCH_UID").getInt(null)
        private val mix = platform("AudioMix")
        private val mixBuilder = builder(mix)
        private val mixConstructor = mixBuilder.getConstructor(rule)
        private val format = api(mixBuilder, "setFormat", mixBuilder, AudioFormat::class.java)
        private val route = api(mixBuilder, "setRouteFlags", mixBuilder, Int::class.javaPrimitiveType!!)
        private val buildMix = api(mixBuilder, "build", mix)
        private val duplicate = mix.getField("ROUTE_FLAG_RENDER").getInt(null) or
            mix.getField("ROUTE_FLAG_LOOP_BACK").getInt(null)
        private val policy = platform("AudioPolicy")
        private val policyBuilder = builder(policy)
        private val policyConstructor = policyBuilder.getConstructor(Context::class.java)
        private val addMix = api(policyBuilder, "addMix", policyBuilder, mix)
        private val buildPolicy = api(policyBuilder, "build", policy)
        private val register = api(AudioManager::class.java, "registerAudioPolicy", Int::class.javaPrimitiveType!!, policy)
        private val unregister = api(AudioManager::class.java, "unregisterAudioPolicy", Void.TYPE, policy)
        private val sink = api(policy, "createAudioRecordSink", AudioRecord::class.java, mix)

        fun open(context: Context, manager: AudioManager, uid: Int, systemCapture: Boolean): IslandMediaAudioInput {
            val rules = ruleBuilder.getConstructor().newInstance()
            addRule.invoke(rules, matchUsage, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            // Some music players report USAGE_UNKNOWN even for CONTENT_TYPE_MUSIC.
            // Usage matches are ORed, and the UID constraint remains mandatory for both.
            addRule.invoke(rules, matchUsage, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_UNKNOWN).build())
            addRule.invoke(rules, matchUid, uid)

            // The platform permits system-only playback capture at up to 16 kHz mono.
            // Keep the UID rule and consume the PCM exclusively inside SystemUI.
            val privileged = allowSystemCapture.takeIf { systemCapture }
            if (privileged != null) {
                privileged.invoke(rules, true)
            } else if (systemCapture) {
                SystemUiGlass.diagnostic("island audio: system capture builder unavailable")
            }
            val channels = if (privileged != null) 1 else 2
            val rate = if (privileged != null) 16000 else 48000
            val channelMask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
            val mixConfig = mixConstructor.newInstance(buildRule.invoke(rules))
            format.invoke(mixConfig, AudioFormat.Builder()
                .setSampleRate(rate)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(channelMask)
                .build())
            route.invoke(mixConfig, duplicate)
            val audioMix = buildMix.invoke(mixConfig)
            val config = policyConstructor.newInstance(context)
            addMix.invoke(config, audioMix)
            val registered = checkNotNull(buildPolicy.invoke(config))
            val status = register.invoke(manager, registered)
            check(status == 0) { "audio loopback registration returned $status" }

            var record: AudioRecord? = null
            try {
                val source = sink.invoke(registered, audioMix) as? AudioRecord
                    ?: error("audio loopback sink unavailable")
                record = source
                check(source.state == AudioRecord.STATE_INITIALIZED &&
                    source.channelCount == channels && source.sampleRate == rate && source.audioFormat == AudioFormat.ENCODING_PCM_16BIT) {
                    "unsupported audio loopback format"
                }
                source.startRecording()
                check(source.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "audio loopback did not start" }
                return IslandMediaAudioInput(manager, registered, unregister, source)
            } catch (error: Exception) {
                runCatching { record?.release() }
                runCatching { unregister.invoke(manager, registered) }.onFailure(error::addSuppressed)
                throw error
            }
        }

        private fun platform(name: String) = Class.forName("android.media.audiopolicy.$name")
        private fun builder(owner: Class<*>) = Class.forName(owner.name + "\$Builder")
        private fun api(owner: Class<*>, name: String, result: Class<*>, vararg args: Class<*>): Method =
            owner.getMethod(name, *args).apply { check(returnType == result) { "incompatible $name" } }
    }
}
