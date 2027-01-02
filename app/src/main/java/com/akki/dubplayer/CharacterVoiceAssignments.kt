package com.akki.dubplayer

/** Resolves persisted voice IDs against voices currently installed on this device. */
object CharacterVoiceAssignments {
    fun resolve(
        speakers: List<DubbingSpeaker>,
        availableVoices: List<HindiVoiceProfile>,
        selectedVoiceIds: Map<String, String>
    ): Map<String, HindiVoiceProfile> {
        require(speakers.map { it.id }.distinct().size == speakers.size) {
            "Detected speaker IDs must be unique"
        }
        require(availableVoices.map { it.id }.distinct().size == availableVoices.size) {
            "Installed Hindi voice IDs must be unique"
        }
        val voicesById = availableVoices
            .filter { it.languageTag.substringBefore('-').equals("hi", ignoreCase = true) }
            .associateBy { it.id }
        return speakers.mapNotNull { speaker ->
            val selected = selectedVoiceIds[speaker.id]?.let(voicesById::get)
            selected?.let { speaker.id to it }
        }.toMap()
    }
}
