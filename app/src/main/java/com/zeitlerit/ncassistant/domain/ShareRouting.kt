package com.zeitlerit.ncassistant.domain

/** What kind of file was shared into the app, from its MIME type. */
enum class SharedKind(
    /** The element shape type a field needs to take this kind directly. */
    val shape: ShapeType,
    /**
     * Whether a generic file field may take it. Such fields belong to task types
     * like OCR ("files like images or PDFs"); audio, video or arbitrary files
     * are not what they expect.
     */
    val fitsGenericFileField: Boolean,
) {
    Image(ShapeType.Image, fitsGenericFileField = true),
    Audio(ShapeType.Audio, fitsGenericFileField = false),
    Video(ShapeType.Video, fitsGenericFileField = false),

    /** Text documents (PDF, Office, Markdown, plain text files): their text can be extracted. */
    Document(ShapeType.File, fitsGenericFileField = true),
    Other(ShapeType.File, fitsGenericFileField = false),
    ;

    companion object {
        private val documentTypes =
            setOf(
                "application/pdf",
                "application/msword",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/vnd.oasis.opendocument.text",
                "application/rtf",
            )

        fun of(mimeType: String?): SharedKind {
            val mime =
                mimeType
                    ?.lowercase()
                    ?.substringBefore(';')
                    ?.trim()
                    .orEmpty()
            return when {
                mime.startsWith("image/") -> Image
                mime.startsWith("audio/") -> Audio
                mime.startsWith("video/") -> Video
                mime.startsWith("text/") || mime in documentTypes -> Document
                else -> Other
            }
        }
    }
}

/** Where shared files go in a task type's form. */
sealed interface ShareTarget {
    val fieldKey: String

    /** Attach the files to this file field. */
    data class Files(
        override val fieldKey: String,
    ) : ShareTarget

    /** Extract the document's text into this text field. */
    data class ImportText(
        override val fieldKey: String,
    ) : ShareTarget
}

object ShareRouting {
    /** Task types that fit each kind best, tried before any other type. */
    private val preferred =
        mapOf(
            SharedKind.Image to listOf("core:image2text:ocr"),
            SharedKind.Audio to listOf("core:audio2text"),
            SharedKind.Document to listOf("core:text2text:summary"),
        )

    private const val TEXT_TASK_TYPE_ID = "core:text2text:summary"

    /**
     * The field of [type] that takes a shared file of [kind]: a field of exactly
     * that kind, else a generic file field (images and documents only, see
     * [SharedKind.fitsGenericFileField]), else (documents only) a text field
     * to extract the text into. Required inputs are preferred over optional ones.
     */
    fun targetIn(
        type: TaskType,
        kind: SharedKind,
    ): ShareTarget? {
        if (type.isChat) return null
        val fields = type.inputs + type.optionalInputs
        val exactField = fields.firstOrNull { it.type.isFile && it.type.elementType == kind.shape && kind.shape != ShapeType.File }
        val genericField = fields.firstOrNull { it.type.elementType == ShapeType.File }.takeIf { kind.fitsGenericFileField }
        val fileField = exactField ?: genericField
        val textField = type.inputs.firstOrNull { it.type == ShapeType.Text }.takeIf { kind == SharedKind.Document }
        return when {
            fileField != null -> ShareTarget.Files(fileField.key)
            textField != null -> ShareTarget.ImportText(textField.key)
            else -> null
        }
    }

    /**
     * The task type to open for shared files: the selected one if it takes them,
     * else the preferred type for the kind, else the first type (in display
     * order) that takes them. Null if
     * no task type on the server can use the file.
     */
    fun taskTypeForFiles(
        types: List<TaskType>,
        kind: SharedKind,
        selected: TaskType?,
    ): TaskType? {
        selected?.takeIf { targetIn(it, kind) != null }?.let { return it }
        preferred[kind]
            .orEmpty()
            .firstNotNullOfOrNull { id -> types.firstOrNull { it.id == id && targetIn(it, kind) != null } }
            ?.let { return it }
        return types.firstOrNull { targetIn(it, kind) != null }
    }

    /** The task type to open for shared text: the selected one unless it is chat, else summary or the first text type. */
    fun taskTypeForText(
        types: List<TaskType>,
        selected: TaskType?,
    ): TaskType? {
        selected?.takeIf { !it.isChat }?.let { return it }
        return types.firstOrNull { it.id == TEXT_TASK_TYPE_ID }
            ?: types.firstOrNull { t -> !t.isChat && t.inputs.any { it.type == ShapeType.Text } }
            ?: types.firstOrNull { !it.isChat }
            ?: selected
    }
}
