package com.glacialhex.hearth.support

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import com.glacialhex.hearth.HearthApp
import com.glacialhex.hearth.model.HomeStore.Outcome
import com.glacialhex.hearth.protocol.BoardCommand
import kotlinx.coroutines.launch

/**
 * Runs the launcher shortcuts ("Switch the lamp", "Switch the plug") and closes at once.
 * It reports success only after the board's ACK. Not exported: no other app may switch
 * the relays.
 */
class ShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as HearthApp
        when (intent.action) {
            ACTION_LAMP -> app.switch("lamp", { app.store.state.value.lamp }, BoardCommand::Lamp)
            ACTION_PLUG -> app.switch("plug", { app.store.state.value.plug }, BoardCommand::Plug)
        }
        finish()
    }

    private fun HearthApp.switch(name: String, isOn: () -> Boolean?, command: (Boolean) -> BoardCommand) {
        connector.resume()
        if (store.state.value.linkKind == null) return tell("Open Hearth and connect to a board first.")
        scope.launch {
            store.awaitBoard { isOn() != null }
            val next = isOn()?.not() ?: return@launch tell("Hearth couldn't reach the board.")
            when (store.perform(command(next))) {
                Outcome.CONFIRMED -> tell("The $name is ${if (next) "on" else "off"}.")
                Outcome.REFUSED -> tell("The board refused that command.")
                Outcome.TIMED_OUT -> tell("The board didn't answer.")
                Outcome.NOT_CONNECTED -> tell("Hearth couldn't reach the board.")
            }
        }
    }

    private fun HearthApp.tell(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private companion object {
        const val ACTION_LAMP = "com.glacialhex.hearth.SWITCH_LAMP"
        const val ACTION_PLUG = "com.glacialhex.hearth.SWITCH_PLUG"
    }
}
