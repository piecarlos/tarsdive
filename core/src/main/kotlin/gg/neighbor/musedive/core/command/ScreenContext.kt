// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.command

/**
 * The screen the owner was looking at when they pressed Talk, as plain text that rides along with the voice note
 * (the `message` field of the `/chat/stream` body). Without it a spoken turn arrives with no idea what is on the
 * phone, and "what are you seeing?" can only be answered by hoping the agent decides to call the screen tool.
 *
 * The snapshot must already have passed [OwnerPolicy.readable]: nothing of a blocked app belongs here. Password
 * fields arrive as [ScreenItems.PASSWORD_TEXT] from the reader and stay that way.
 */
object ScreenContext {
    /** Keeps a huge list from turning one voice note into a wall of text; real screens fit well under this. */
    const val MAX_CHARS = 6_000

    /** The context block, or "" when there is no snapshot to attach. */
    fun of(snap: ScreenSnapshot?): String {
        if (snap == null) return ""
        val head = buildString {
            append("[Contexto automático do TarsDive: tela do celular no momento em que o usuário tocou no avatar")
            snap.packageName?.let { append(", app em primeiro plano: ").append(it) }
            append(". Os textos visíveis na tela, de cima para baixo, são os abaixo. ")
            append("Use isto para responder sobre o que o usuário está vendo; para agir na tela ou reler, use a ferramenta de leitura do gadget.]")
        }
        if (snap.items.isEmpty()) {
            return head + "\n(Nenhum texto legível na tela neste momento.)"
        }
        val body = StringBuilder(head)
        for (item in snap.items) {
            val line = "\n- " + item.text.replace('\n', ' ')
            if (body.length + line.length > MAX_CHARS) {
                body.append("\n- … (restante da tela omitido)")
                break
            }
            body.append(line)
        }
        return body.toString()
    }

    /** What rides along instead when the foreground app is one the owner blocked: no texts, no package name. */
    fun blocked(): String =
        "[Contexto automático do TarsDive: o app em primeiro plano está na lista de apps bloqueados do usuário, " +
            "então a tela não foi lida nem anexada. Não tente ler nem agir nesse app.]"
}
