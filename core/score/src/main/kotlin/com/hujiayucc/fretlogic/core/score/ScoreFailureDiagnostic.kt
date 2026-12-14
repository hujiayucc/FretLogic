package com.hujiayucc.fretlogic.core.score

/** Safe-to-copy failure metadata. It deliberately excludes exception messages and request data. */
data class ScoreFailureDiagnostic(
    val stage: ScoreStage,
    val protocol: ScoreApiProtocol?,
    val summaryCode: String,
    val exceptionType: String,
    val page: Int? = null,
    val pageCount: Int? = null,
    val image: ScoreImageInfo? = null,
    val modelReason: String? = null,
    val modelIssue: String? = null,
    val responseSummary: String? = null
)

fun scoreFailureDiagnostic(
    failure: Throwable,
    stage: ScoreStage,
    protocol: ScoreApiProtocol?
): ScoreFailureDiagnostic {
    val code = when (failure) {
        is ScoreIssue -> scoreIssueCode(failure.reason)
        is ScoreHttpException -> "http_${failure.status}"
        is MissingScoreApiConfig -> "missing_api_config"
        else -> "request_failed"
    }
    val type = failure.javaClass.simpleName.takeIf { it.matches(Regex("[A-Za-z][A-Za-z0-9]{0,63}")) }
        ?: "Exception"
    val issue = failure as? ScoreIssue
    return ScoreFailureDiagnostic(stage, protocol, code, type,
        issue?.diagnosticPage, issue?.diagnosticPageCount, issue?.diagnosticImage,
        issue?.diagnosticModelReason, issue?.diagnosticModelIssue, issue?.diagnosticResponseSummary)
}

private fun scoreIssueCode(reason: Int): String = when (reason) {
    R.string.ai_issue_input -> "ai_issue_input"
    R.string.ai_issue_network -> "ai_issue_network"
    R.string.ai_issue_timeout -> "ai_issue_timeout"
    R.string.ai_issue_protocol -> "ai_issue_protocol"
    R.string.ai_issue_limit -> "ai_issue_limit"
    R.string.ai_issue_size -> "ai_issue_size"
    R.string.ai_issue_finish -> "ai_issue_finish"
    R.string.ai_issue_refusal -> "ai_issue_refusal"
    R.string.ai_issue_empty -> "ai_issue_empty"
    R.string.ai_issue_service -> "ai_issue_service"
    R.string.ai_issue_disconnect -> "ai_issue_disconnect"
    R.string.ai_issue_json -> "ai_issue_json"
    R.string.ai_issue_field -> "ai_issue_field"
    R.string.ai_issue_score_document -> "ai_issue_score_document"
    R.string.ai_issue_unreadable -> "ai_issue_unreadable"
    R.string.ai_issue_meter -> "ai_issue_meter"
    R.string.ai_issue_bpm -> "ai_issue_bpm"
    R.string.ai_issue_position -> "ai_issue_position"
    R.string.ai_issue_technique -> "ai_issue_technique"
    R.string.ai_issue_collision -> "ai_issue_collision"
    R.string.ai_issue_mixed -> "ai_issue_mixed"
    R.string.ai_issue_meter_change -> "ai_issue_meter_change"
    R.string.ai_issue_tempo_change -> "ai_issue_tempo_change"
    R.string.ai_issue_resolution_change -> "ai_issue_resolution_change"
    R.string.ai_issue_instrument_change -> "ai_issue_instrument_change"
    R.string.ai_issue_tick -> "ai_issue_tick"
    R.string.ai_issue_no_notes -> "ai_issue_no_notes"
    else -> "score_issue"
}
