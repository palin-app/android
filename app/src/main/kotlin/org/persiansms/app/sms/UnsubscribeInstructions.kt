package org.persiansms.app.sms

import org.persiansms.app.text.PersianSearch

internal data class UnsubscribeEvidence(val instruction: Boolean = false, val confirmation: Boolean = false)

internal fun unsubscribeEvidence(body: String, senderAddress: String? = null): UnsubscribeEvidence {
    if (body.length > MAX_OUTGOING_SMS_LENGTH) return UnsubscribeEvidence()
    val lines = body.lineSequence().map { PersianSearch.normalize(it) }.filter { it.isNotEmpty() }.toList()
    val confirmation = lines.any { text -> confirmations.any { it.matches(text) } }
    if (senderAddress == null || confirmation || lines.none { '1' in it }) return UnsubscribeEvidence(confirmation = confirmation)
    val joined = lines.joinToString(" ")
    val sender = unsubscribeRecipient(senderAddress)
    val instruction = (lines.any(::containsInstruction) || (lines.size > 1 && containsInstruction(joined))) &&
        !unsafeRedirect.containsMatchIn(joined) && !negation.containsMatchIn(joined) &&
        numericRedirect.findAll(joined).all {
            smsDestination(it.groupValues[1])?.let(::unsubscribeRecipient) == sender
        } && !declaresNoSmsReplies(body)
    return UnsubscribeEvidence(instruction, confirmation)
}

private fun containsInstruction(text: String): Boolean {
    if ('1' !in text) return false
    val plainText = numericRedirect.replace(links.replace(text, " "), " ")
    return instructions.any { it.containsMatchIn(plainText) }
}

internal fun unsubscribeRecipient(address: String): String =
    when {
        address.matches(internationalIranNumber) -> "0" + address.takeLast(10)
        else -> address
    }

private val internationalIranNumber = Regex("""(?:\+98|0098|98)[1-9][0-9]{9}""")
private const val gap = """[\s.:=：،,؛;!?؟«»"'“”()\[\]*/#|–—-]*"""
private const val start = """(?<![\p{L}\p{N}/@])"""
private const val code = """(?<![+\p{N}])1 ?1(?!\p{N}|(?:\s+|[.:,،٫/–—-]\s*)\p{N})"""
private const val end = """(?=\s*(?:$|[.!؟?؛;،,…»)\]"'*#]))"""
private const val wordEnd = """(?![\p{L}\p{N}])"""
private const val persianOptOut = """(?:لغو(?: ?(?:عضویت|اشتراک|دریافت)(?: ?پیامک(?: ?های)?(?: ?تبلیغاتی)?)?| ?پیامک(?: ?های)? ?تبلیغاتی)?|انصراف ?از ?(?:عضویت|اشتراک)|توقف ?پیامک(?: ?های)? ?تبلیغاتی)"""
private const val persianAction = """(?:(?:را ?)?(?:ارسال ?(?:کنید|نمایید)|بفرستید|پیامک ?کنید|(?:پاسخ|جواب) ?دهید))"""
private const val persianSend = """(?:ارسال|بفرستید|پیامک ?کنید|(?:پاسخ|جواب) ?دهید)"""
private const val arabicOptOut = """(?:ل)?[إا]لغاء ?(?:الاشتراک|اشتراک)"""
private const val arabicAction = """(?:[أا]رسل|[أا]رسِل|رد(?: ?ب)?)"""
private const val englishOptOut = """(?:unsubscribe|opt[ -]?out)"""
private const val englishSend = """(?:reply(?: ?with)?|text|send)"""

private val links = Regex("""(?:https?://|www\.)\S+""")
private val numericRedirect = Regex(
    """(?:به ?(?:شماره|سر ?شماره|کد)?|[إا]لى ?(?:الرقم)?|\b(?:to|at) +(?:the +)?(?:number)?)""" +
        """[\s:=：،,]*(\+?[0-9](?:[0-9]|[ .()-](?=[0-9])){0,31})""",
)
private val unsafeRedirect = Regex(
    """(?:(?:به|to|at|[إا]لى)\s+(?:https?://|www\.|\S+@)|""" +
        """به ?(?:شماره|سر ?شماره) ?(?:زیر|دیگر)|(?:to|at) +(?>another|the following) +number)""",
)

private val negation = Regex(
    """(?:عدم ?لغو|نفرستید|ارسال ?نکنید|پیامک ?نزنید|(?:پاسخ|جواب) ?ندهید|لا ?ترسل|""" +
        """(?:\bdo not|\bdon['’]t|\bnever) +(?:send|text|reply))""",
)

private val instructions = listOf(
    Regex("""$start$persianOptOut$gap(?:(?:عدد|کد|شماره)$gap)?$code$gap$persianAction$wordEnd"""),
    Regex("""$start$persianSend$gap(?:(?:عدد|کد)$gap)?$code$gap(?:برای|جهت|به ?منظور)$gap$persianOptOut$end"""),
    Regex("""$start(?:(?:عدد|کد)$gap)?$code$gap(?:را$gap)?(?:برای|جهت)$gap$persianOptOut$gap$persianAction$wordEnd"""),
    Regex("""$start(?:برای|جهت)$gap$persianOptOut$gap$persianSend$gap(?:(?:عدد|کد)$gap)?$code$end"""),
    Regex("""$start$persianOptOut$gap$code$end"""),
    Regex("""$start$arabicOptOut$gap(?:الاشتراک$gap)?$arabicAction$gap(?:(?:الرقم|رقم)$gap)?$code$end"""),
    Regex("""$start$arabicAction$gap(?:(?:الرقم|رقم)$gap)?$code$gap$arabicOptOut$wordEnd"""),
    Regex("""$start$englishSend$gap$code$gap(?:to|for)$gap$englishOptOut$wordEnd"""),
    Regex("""$start(?:to$gap)?$englishOptOut$gap$englishSend$gap$code$end"""),
    Regex("""$start$englishOptOut$gap$code$end"""),
)

private val confirmations = listOf(
    Regex("""^(?:مشترک گرامی[،,:]?\s*)?(?:لغو (?:عضویت|اشتراک) شما با موفقیت انجام شد|""" +
        """(?:عضویت|اشتراک) شما (?:با موفقیت )?لغو شد|شما با موفقیت لغو عضویت شدید|""" +
        """لغو پیامک(?: های)? تبلیغاتی با موفقیت انجام شد|دریافت پیامک(?: های)? تبلیغاتی برای شما غیرفعال شد)[.!؟… ]*$"""),
    Regex("""^تم [إا]لغاء اشتراکک(?: بنجاح)?[.!؟… ]*$"""),
    Regex("""^(?:you (?:have been|are now) (?:successfully )?unsubscribed|""" +
        """you(?:'ve|’ve) been (?:successfully )?unsubscribed|your subscription (?:has been|was) (?:successfully )?cancelled)[.! ]*$"""),
)
