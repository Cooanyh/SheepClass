package com.sheepclass.app.asr

import kotlin.math.abs

data class FinalizedUtterance(
    val utteranceKey: String,
    val text: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val isUpdate: Boolean = false
)

data class UtteranceUpdateResult(
    val finalizedUtterances: List<FinalizedUtterance>,
    val activeDraftText: String
)

/**
 * Reconciles cumulative snapshots returned by Volcengine bigmodel_async into
 * finalized sentences (definite == true) and a live draft string (definite == false).
 *
 * Tracks finalized utterances by start_time window rather than array index so that:
 * 1) Server sliding-window index shifts never drop newly finalized sentences;
 * 2) Second-pass rescoring or appended speaker clauses update the existing sentence in place.
 */
class UtteranceTracker {

    private data class TrackedUtterance(
        val key: String,
        var startTimeMs: Long,
        var endTimeMs: Long,
        var text: String
    )

    private var connectionEpoch: Long = 0L
    private var nextUtteranceSeq: Int = 0
    private val committedUtterances = ArrayList<TrackedUtterance>()
    private var latestDraftText: String = ""
    private var latestDraftStartMs: Long = 0L
    private var latestDraftEndMs: Long = 0L
    private var lastSubmittedTextSnapshot: String = ""

    @Synchronized
    fun onNewConnectionEpoch(epoch: Long) {
        connectionEpoch = epoch
        nextUtteranceSeq = 0
        committedUtterances.clear()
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
            for (utt in utterances) {
                val cleanText = utt.text.trim()
                if (cleanText.isEmpty()) continue

                if (utt.definite) {
                    val existing = findMatchingCommitted(utt.start_time, utt.end_time, cleanText)
                    if (existing != null) {
                        if (cleanText != existing.text) {
                            existing.text = cleanText
                            existing.endTimeMs = maxOf(existing.endTimeMs, utt.end_time)
                            newlyFinalized.add(
                                FinalizedUtterance(
                                    utteranceKey = existing.key,
                                    text = cleanText,
                                    startTimeMs = existing.startTimeMs,
                                    endTimeMs = existing.endTimeMs,
                                    isUpdate = true
                                )
                            )
                        }
                    } else {
                        val key = "$connectionEpoch:${nextUtteranceSeq++}:${utt.start_time}"
                        committedUtterances.add(
                            TrackedUtterance(
                                key = key,
                                startTimeMs = utt.start_time,
                                endTimeMs = utt.end_time,
                                text = cleanText
                            )
                        )
                        newlyFinalized.add(
                            FinalizedUtterance(
                                utteranceKey = key,
                                text = cleanText,
                                startTimeMs = utt.start_time,
                                endTimeMs = utt.end_time,
                                isUpdate = false
                            )
                        )
                    }
                } else {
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
        nextUtteranceSeq = 0
        committedUtterances.clear()
        latestDraftText = ""
        latestDraftStartMs = 0L
        latestDraftEndMs = 0L
        lastSubmittedTextSnapshot = ""
    }

    private fun findMatchingCommitted(
        startTimeMs: Long,
        endTimeMs: Long,
        cleanText: String
    ): TrackedUtterance? {
        if (startTimeMs == 0L && endTimeMs == 0L) {
            return committedUtterances.lastOrNull { it.text == cleanText }
        }
        return committedUtterances.lastOrNull { existing ->
            abs(existing.startTimeMs - startTimeMs) <= TIME_MATCH_TOLERANCE_MS
        }
    }

    private fun flushPendingDraftInternal(): List<FinalizedUtterance> {
        val clean = latestDraftText.trim()
        if (clean.isEmpty()) return emptyList()
        val key = "$connectionEpoch:tail:${nextUtteranceSeq++}:${System.nanoTime()}"
        committedUtterances.add(
            TrackedUtterance(
                key = key,
                startTimeMs = latestDraftStartMs,
                endTimeMs = latestDraftEndMs,
                text = clean
            )
        )
        latestDraftText = ""
        return listOf(
            FinalizedUtterance(
                utteranceKey = key,
                text = clean,
                startTimeMs = latestDraftStartMs,
                endTimeMs = latestDraftEndMs,
                isUpdate = false
            )
        )
    }

    companion object {
        private const val TIME_MATCH_TOLERANCE_MS = 250L
    }
}
