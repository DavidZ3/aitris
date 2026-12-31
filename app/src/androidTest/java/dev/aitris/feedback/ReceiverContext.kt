package dev.stackfall.feedback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager

/**
 * A context that records the registered receivers instead of registering them, so that a test can
 * deliver the "becoming noisy" broadcast, which only the system may send.
 */
internal class ReceiverContext(base: Context) : ContextWrapper(base) {
    val receivers = mutableListOf<BroadcastReceiver>()

    override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?): Intent? {
        check(filter!!.hasAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        receivers.add(receiver!!)
        return null
    }

    override fun unregisterReceiver(receiver: BroadcastReceiver?) {
        require(receivers.remove(receiver)) { "not registered" }
    }

    fun unplugHeadphones() {
        receivers.toList().forEach { it.onReceive(this, Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY)) }
    }
}
