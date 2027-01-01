package dev.grumb13.soulshelper.collage

/**
 * Fejl fra billedfilerne eller Galleri, med en forklaring spilleren kan handle på. Ren Kotlin,
 * så teksten og inddelingen kan prøves uden Android.
 */
class CollageError(
    val kind: Kind,
    detail: String? = null,
    cause: Throwable? = null
) : Exception(detail ?: kind.name, cause) {
    enum class Kind { STORAGE, MEDIA_STORE, OUT_OF_MEMORY, MISSING_PICTURE, EMPTY, UNKNOWN }

    val title: String get() = when (kind) {
        Kind.STORAGE -> "Not enough storage"
        Kind.MEDIA_STORE -> "Android couldn't save the file"
        Kind.OUT_OF_MEMORY -> "Not enough memory"
        Kind.MISSING_PICTURE -> "A picture is missing"
        Kind.EMPTY -> "No pictures to save"
        Kind.UNKNOWN -> "The file wasn't saved"
    }

    /** Kort råd uden løfte om, at billederne er gemt; til et enkelt skærmbillede. */
    val hint: String get() = when (kind) {
        Kind.STORAGE -> "Free up space and try again."
        Kind.MEDIA_STORE -> "Try again in a moment."
        Kind.OUT_OF_MEMORY -> "Close some apps and try again."
        Kind.MISSING_PICTURE -> "Take the picture again."
        Kind.EMPTY -> "Take at least one picture first."
        Kind.UNKNOWN -> "Try again."
    }

    /** Til collager, hvor de enkelte billeder bliver liggende uanset fejlen. */
    val advice: String get() = when (kind) {
        Kind.EMPTY -> hint
        Kind.MISSING_PICTURE -> "$hint Your other pictures are kept."
        else -> "$hint Your pictures are kept."
    }
}
