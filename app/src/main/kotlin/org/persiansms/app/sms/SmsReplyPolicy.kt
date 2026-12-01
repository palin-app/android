package org.persiansms.app.sms

import org.persiansms.app.text.PersianSearch

internal fun declaresNoSmsReplies(body: String): Boolean = body.lineSequence().any { line ->
    val text = PersianSearch.normalize(line)
    noReplyStatements.any { it.containsMatchIn(text) }
}

private val noReplyStatements = listOf(
    Regex("""(?<![\p{L}\p{N}])به این (?:پیامک|پیام|شماره|سرشماره) (?:پاسخ|جواب) ندهید$statementEnd"""),
    Regex("""(?<![\p{L}\p{N}])این (?:پیامک|پیام|شماره|سرشماره) (?:یک ?طرفه است|پاسخ نمی ?پذیرد|قابل پاسخ ?گویی نیست)$statementEnd"""),
    Regex("""(?<![\p{L}\p{N}])امکان (?:ارسال )?(?:پاسخ|جواب|پاسخ ?گویی) به این (?:پیامک|پیام|شماره|سرشماره) (?:وجود ندارد|نیست)$statementEnd"""),
    Regex("""(?:^|[.!؟?؛;] ?)(?:لطفا[،,]? )?(?:پاسخ|جواب) ندهید$statementEnd"""),
    Regex("""\b(?:do not|don['’]t) (?:reply|respond) to this (?:sms|message|text|number)$statementEnd"""),
    Regex("""(?:^|[.!?;] ?)(?:please )?(?:do not|don['’]t) (?:reply|respond)$statementEnd"""),
    Regex("""\bthis (?:number|sender) (?:does not|doesn['’]t) (?:accept|receive) replies$statementEnd"""),
    Regex("""\breplies to this (?:sms|message|text|number) (?:are not|aren['’]t) (?:accepted|supported)$statementEnd"""),
    Regex("""\bthis is a (?:one[- ]way|no[- ]reply) (?:sms|message)$statementEnd"""),
)

private const val statementEnd = """(?=$| ?[.!؟?؛;…])"""
