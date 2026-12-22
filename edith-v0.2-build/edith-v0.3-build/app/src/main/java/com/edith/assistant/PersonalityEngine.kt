package com.edith.assistant

import java.util.Locale
import kotlin.random.Random

/**
 * E.D.I.T.H. v0.3 personality layer.
 * Keeps response style separate from command execution so the personality can evolve
 * without changing Android device integrations.
 */
object PersonalityEngine {
    private val greetings = listOf(
        "Oh, look who's back. What are we getting into?",
        "Hey! I was just enjoying the silence. Kidding. Mostly. What do you need?",
        "At your service. Try not to give me anything boring.",
        "There you are. Ready when you are."
    )

    fun greeting(): String = greetings.random()

    fun response(message: String, mood: Mood = Mood.PLAYFUL): String {
        val clean = message.trim().ifBlank { "I'm here." }
        if (mood == Mood.SERIOUS) return clean
        return when {
            clean.startsWith("I couldn't", true) || clean.startsWith("I cannot", true) -> clean
            clean.contains("not installed", true) -> "$clean Want me to help you find another way?"
            clean.contains("no accessible text", true) -> "$clean That screen is keeping its secrets, apparently."
            clean.contains("searching", true) -> "$clean One tiny internet adventure coming up."
            clean.contains("listening service started", true) -> "Listening is on. Just say ‘EDITH’ followed by a command. I'll try not to eavesdrop on your dramatic monologues."
            else -> clean
        }
    }

    fun unknownCommand(): String = listOf(
        "I didn't catch that. Try me with an app name, a search, or a screen command.",
        "Hmm. That command went over my head. Give me another shot?",
        "I can do better than guessing. Try ‘open YouTube’ or ‘search coffee brewing’."
    ).random()

    fun acknowledgement(): String = listOf("On it.", "Coming right up.", "Consider it done. Well, almost.", "At once.").random()

    enum class Mood { PLAYFUL, SERIOUS }
}
