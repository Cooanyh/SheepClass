package com.sheepclass.app.asr

data class FinalizedUtterance(
    val utteranceKey: String,
    val text: String,
    val startTimeMs: Long,
    val endTimeMs: Long
)

data class UtteranceUpdateResult(
    val finalizedUtterances: List<FinalizedUtterance>,
    val activeDraftText: String
)

/**
 * Reconciles cumulative snapshots returned by Volcengine bigmodel_async into
 * immutable finalized sentences (definite == true) and a live draft string (definite == false).
 */
class UtteranceTracker {

    private var connectionEpoch: Long = 0L
    private val committedKeys = HashSet<String>()
    private var latestDraftText: String = ""
    private var latestDraftStartMs: Long = 0L
    private var latestDraftEndMs: Long = 0L
    private var lastSubmittedTextSnapshot: String = ""

    @Synchronized
    fun onNewConnectionEpoch(epoch: Long) {
        connectionEpoch = epoch
        latestDraftText = ""
        latestDraftStartMs = 0L
        latestDraftEndMs = 0L
        lastSubmittedTextSnapshot = ""
    }

    @Synchronized
    fun processResponse(
        result: VolcAsrResult?,
        isLastPackage: Boolean
    ): UtteranceUpdateResult {
        if (result == null) {
            val forced = if (isLastPackage) flushPendingDraftInternal() else emptyList()
            return UtteranceUpdateResult(forced, latestDraftText)
        }

        val utterances = result.utterances
        val newlyFinalized = ArrayList<FinalizedUtterance>()
        val draftBuilder = StringBuilder()
        var draftStart = 0L
        var draftEnd = 0L

        if (utterances.isNotEmpty()) {
            utterances.forEachIndexed { index, utt ->
                val cleanText = utt.text.trim()
                val key = "$connectionEpoch:$index"

                if (utt.definite) {
                    if (cleanText.isNotEmpty() && committedKeys.add(key)) {
                        newlyFinalized.add(
                            FinalizedUtterance(
                                utteranceKey = key,
                                text = cleanText,
                                startTimeMs = utt.start_time,
                                endTimeMs = utt.end_time
                            )
                        )
                    }
                } else if (cleanText.isNotEmpty()) {
                    if (draftBuilder.isEmpty()) {
                        draftStart = utt.start_time
                    }
                    draftEnd = utt.end_time
                    draftBuilder.append(cleanText)
                }
            }

            latestDraftText = draftBuilder.toString()
            if (latestDraftText.isNotEmpty()) {
                latestDraftStartMs = draftStart
                latestDraftEndMs = draftEnd
            }
        } else {
            val fullText = result.text.trim()
            if (fullText.isNotEmpty() && fullText != lastSubmittedTextSnapshot) {
                latestDraftText = fullText
                if (isLastPackage) {
                    lastSubmittedTextSnapshot = fullText
                }
            }
        }

        if (isLastPackage) {
            val flushed = flushPendingDraftInternal()
            newlyFinalized.addAll(flushed)
        }

        return UtteranceUpdateResult(
            finalizedUtterances = newlyFinalized,
            activeDraftText = latestDraftText
        )
    }

    @Synchronized
    fun flushPendingDraft(): List<FinalizedUtterance> = flushPendingDraftInternal()

    @Synchronized
    fun resetAll() {
        connectionEpoch = 0L
        committedKeys.clear()
        latestDraftText = ""
        latestDraftStartMs = 0L
        latestDraftEndMs = 0L
        lastSubmittedTextSnapshot = ""
    }

    private fun flushPendingDraftInternal(): List<FinalizedUtterance> {
        val clean = latestDraftText.trim()
        if (clean.isEmpty()) return emptyList()
        val key = "$connectionEpoch:tail:${System.nanoTime()}"
        committedKeys.add(key)
        latestDraftText = ""
        return listOf(
            FinalizedUtterance(
                utteranceKey = key,
                text = clean,
                startTimeMs = latestDraftStartMs,
                endTimeMs = latestDraftEndMs
            )
        )
    }
}
