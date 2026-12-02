package org.persiansms.app.sms

import java.text.Normalizer
import java.util.Locale

internal enum class UnsubscribeConfidence { Explicit, Shorthand, Ambiguous }
internal enum class UnsubscribeEligibility { Bulk, Individual, Review }
internal enum class UnsubscribeIssue { UrlSuffix, Alternative, InvalidDestination, Conflicting, NoReply }

internal data class UnsubscribeInstruction(
    val command: String,
    val explicitDestination: String?,
    val span: IntRange,
    val confidence: UnsubscribeConfidence,
    val ambiguity: Boolean,
    val eligibility: UnsubscribeEligibility,
    val destination: String?,
    val issue: UnsubscribeIssue?,
)

internal data class UnsubscribeEvidence(val instruction: Boolean = false, val confirmation: Boolean = false)

internal fun unsubscribeEvidence(body: String, senderAddress: String? = null): UnsubscribeEvidence {
    val confirmed = confirmsUnsubscribe(body)
    return UnsubscribeEvidence(
        !confirmed && senderAddress != null &&
            unsubscribeInstructions(body, senderAddress).any { it.eligibility == UnsubscribeEligibility.Bulk },
        confirmed,
    )
}

internal fun unsubscribeInstructions(body: String, senderAddress: String): List<UnsubscribeInstruction> {
    if (body.length > MAX_OUTGOING_SMS_LENGTH) return emptyList()
    val normalized = normalizeUnsubscribeText(body)
    val input = normalized.text
    if (optOutCue.find(input) == null) return emptyList()
    val sender = unsubscribeAddress(senderAddress)
    val noReply = declaresNoSmsReplies(body)
    val results = linkedMapOf<Int, UnsubscribeInstruction>()
    val urlSpans = embeddedUrls.findAll(input).map(MatchResult::range).toList()
    for (grammar in grammars) {
        var urlIndex = 0
        for (match in grammar.pattern.findAll(input)) {
            while (urlIndex < urlSpans.size && urlSpans[urlIndex].last < match.range.first) urlIndex++
            if (urlIndex < urlSpans.size && match.range.first in urlSpans[urlIndex]) continue
            val command = match.groups[grammar.commandGroup] ?: continue
            if (command.range.first in results) continue
            parseInstruction(normalized, match, command, grammar, sender, noReply)?.let {
                results[command.range.first] = it
            }
        }
    }
    if (results.isEmpty()) return emptyList()
    val instructions = results.values.sortedBy { it.span.first }
    val eleven = instructions.filter { it.command == "11" }
    val routes = eleven.mapNotNull { it.destination?.let(::unsubscribeRecipient) }.toSet()
    val unclearRoute = eleven.any { it.ambiguity || it.issue == UnsubscribeIssue.InvalidDestination }
    return instructions.map {
        if (it.eligibility != UnsubscribeEligibility.Review && (routes.size > 1 || unclearRoute)) {
            it.copy(
                confidence = UnsubscribeConfidence.Ambiguous, ambiguity = true,
                eligibility = UnsubscribeEligibility.Review, destination = null, issue = UnsubscribeIssue.Conflicting,
            )
        } else it
    }
}

internal fun confirmsUnsubscribe(body: String): Boolean =
    body.length <= MAX_OUTGOING_SMS_LENGTH && normalizeUnsubscribeText(body).text.lineSequence().any { line ->
        confirmations.any { it.matches(line.trim()) }
    }

internal fun isUnsubscribeReply(body: String): Boolean =
    body.length <= MAX_OUTGOING_SMS_LENGTH && normalizeUnsubscribeText(body).text.trim() == "11"

internal fun unsubscribeAddress(raw: String): String? {
    if (raw.length !in 1..64) return null
    val address = normalizeUnsubscribeText(raw).text.trim()
    if (!phoneToken.matches(address)) return null
    val number = address.filter { it == '+' || it in '0'..'9' }
    val digits = number.removePrefix("+")
    val international = digits.startsWith("00")
    if (digits.toSet().size < 2) return null
    return number.takeIf {
        when {
            it.startsWith("+") -> digits.length in 7..15 && digits.first() != '0'
            international -> digits.length in 9..17 && digits[2] != '0'
            else -> digits.length in 4..15
        }
    }
}

internal fun unsubscribeRecipient(address: String): String = when {
    internationalIranNumber.matches(address) -> "0" + address.takeLast(10)
    address.startsWith("00") -> "+" + address.substring(2)
    else -> address
}

internal fun unsubscribeSenderKey(address: String): String? =
    unsubscribeAddress(address)?.let(::unsubscribeRecipient)
        ?: address.takeIf { it.length in 1..64 }?.let { normalizeUnsubscribeText(it).text.trim() }
            ?.takeIf { it.isNotBlank() }?.let { "sender|$it" }

private data class NormalizedUnsubscribeText(val text: String, val starts: List<Int>, val ends: List<Int>) {
    fun originalSpan(start: Int, end: Int): IntRange = starts[start] until ends[end - 1]
}

private fun normalizeUnsubscribeText(value: String): NormalizedUnsubscribeText {
    val text = StringBuilder(value.length)
    val starts = ArrayList<Int>(value.length)
    val ends = ArrayList<Int>(value.length)
    var offset = 0
    while (offset < value.length) {
        val source = value.codePointAt(offset)
        val next = offset + Character.charCount(source)
        val original = value.substring(offset, next)
        val folded = if (source in 0xFB50..0xFFEF) Normalizer.normalize(original, Normalizer.Form.NFKC) else original
        for (character in folded.lowercase(Locale.ROOT)) {
            val digit = Character.digit(character, 10)
            val type = Character.getType(character)
            val normalized = when {
                type == Character.FORMAT.toInt() || character == '\u0640' || character == '\u034f' ||
                    character in '\ufe00'..'\ufe0f' -> continue
                character in '\u0600'..'\u08ff' && type == Character.NON_SPACING_MARK.toInt() -> continue
                digit >= 0 -> '0' + digit
                character in "\r\n\u0085\u2028\u2029" -> '\n'
                character.isWhitespace() || Character.isSpaceChar(character) -> ' '
                character == 'ي' || character == 'ى' -> 'ی'
                character == 'ك' -> 'ک'
                character in "−‐‑‒–—" -> '-'
                else -> character
            }
            if (normalized.isWhitespace() && text.lastOrNull()?.isWhitespace() == true) {
                if (normalized == '\n') text.setCharAt(text.lastIndex, '\n')
                ends[ends.lastIndex] = next
            } else {
                text.append(normalized)
                starts.add(offset)
                ends.add(next)
            }
        }
        offset = next
    }
    return NormalizedUnsubscribeText(text.toString(), starts, ends)
}

private data class InstructionGrammar(
    val pattern: Regex,
    val action: Boolean = false,
    val reverse: Boolean = false,
    val commandGroup: Int = 1,
)

private fun parseInstruction(
    normalized: NormalizedUnsubscribeText,
    match: MatchResult,
    commandGroup: MatchGroup,
    grammar: InstructionGrammar,
    sender: String?,
    noReply: Boolean,
): UnsubscribeInstruction? {
    val input = normalized.text
    val start = match.range.first
    val before = input.substring((start - 48).coerceAtLeast(0), start)
    if (nonInstructionPrefix.containsMatchIn(before)) return null
    val command = commandGroup.value.replace(" ", "")
    val commandEnd = commandGroup.range.last + 1
    val after = input.substring(commandEnd, (commandEnd + 96).coerceAtMost(input.length))
    if (numericContinuation.containsMatchIn(after) || nonInstructionTail.containsMatchIn(after)) return null

    val explicitBefore = if (grammar.commandGroup == 2) match.groups[1]?.value else null
    val routeStart = if (grammar.reverse) match.range.last + 1 else commandEnd
    val routeTail = input.substring(routeStart, (routeStart + 192).coerceAtMost(input.length))
    val explicitAfter = at(route, routeTail)?.value
    val destinationText = explicitBefore ?: explicitAfter
    val rawDestination = destinationText?.let {
        at(route, it)?.groups?.get(1)?.value.orEmpty().trimEnd('.', ',', '،', ')', ']', '»', '"', '\'')
    }
    val saysSameSender = rawDestination != null && sameSender.matches(rawDestination)
    val codeSuffix = if (!grammar.reverse && destinationText == null && command.all { it in '0'..'9' }) {
        at(domainSuffix, after)
    } else null
    val commandTail = if (destinationText == null) at(replyAction, after) else null
    if (!grammar.reverse && command.all { it in '0'..'9' } && destinationText == null &&
        codeSuffix == null && commandTail == null && after.firstOrNull()?.isLetterOrDigit() == true &&
        at(repeatedShorthand, after) == null
    ) return null
    if (numericAmountContext.containsMatchIn(after) || (grammar.reverse && reverseServiceTail.containsMatchIn(
            input.substring(match.range.last + 1, (match.range.last + 49).coerceAtMost(input.length)),
        ))
    ) return null

    val labeledDestination = rawDestination?.takeUnless { saysSameSender }
    val target = if (labeledDestination == null) sender else unsubscribeAddress(labeledDestination)
    val crossDestination = target != null && target.let(::unsubscribeRecipient) != sender?.let(::unsubscribeRecipient)
    val routeEnd = routeStart + explicitAfter.orEmpty().length
    val anchorEnd = maxOf(match.range.last + 1, routeEnd, commandEnd + (codeSuffix?.value ?: commandTail?.value).orEmpty().length)
    val localText = input.substring(start, (anchorEnd + 28).coerceAtMost(input.length))
    val issue = when {
        codeSuffix != null -> UnsubscribeIssue.UrlSuffix
        command != "11" -> UnsubscribeIssue.Alternative
        explicitBefore != null && explicitAfter != null && explicitBefore != explicitAfter -> UnsubscribeIssue.Conflicting
        target == null || destinationText != null && rawDestination.isNullOrBlank() ||
            explicitAfter != null && at(continuedDestination, routeTail.substring(explicitAfter.length)) != null ->
            UnsubscribeIssue.InvalidDestination
        negativeInstruction.containsMatchIn(localText) || (noReply && !crossDestination) -> UnsubscribeIssue.NoReply
        else -> null
    }
    val ambiguous = issue == UnsubscribeIssue.UrlSuffix || issue == UnsubscribeIssue.Conflicting
    return UnsubscribeInstruction(
        command, labeledDestination, normalized.originalSpan(start, anchorEnd),
        when {
            ambiguous -> UnsubscribeConfidence.Ambiguous
            grammar.action || commandTail != null || destinationText != null -> UnsubscribeConfidence.Explicit
            else -> UnsubscribeConfidence.Shorthand
        },
        ambiguous,
        when {
            issue != null -> UnsubscribeEligibility.Review
            crossDestination -> UnsubscribeEligibility.Individual
            else -> UnsubscribeEligibility.Bulk
        },
        target.takeIf { issue == null }, issue,
    )
}

private fun at(pattern: Regex, input: String): MatchResult? = pattern.find(input)?.takeIf { it.range.first == 0 }

private val internationalIranNumber = Regex("""(?:\+98|0098|98)[1-9][0-9]{9}""")
private val phoneToken = Regex("""\+?[0-9]+(?:[ -][0-9]+)*""")
private const val edge = """(?<![\p{L}\p{N}/@])"""
private const val gap = """[\s:=،؛;,.!؟?«»"'“”()\[\]*/#|‐-]{0,40}"""
private const val contextGap = """[ :=،؛;,.«»"'()\[\]*/#|-]{0,24}"""
private const val routeGap = """[ :=،,«»"'()\[\]*-]{0,24}"""
private const val persianOptOut = """(?:لغو(?: ?(?:عضویت|اشتراک|(?:دریافت ?)?پیامک(?: ?های)?(?: ?تبلیغاتی)?))?|انصراف ?از ?(?:عضویت|اشتراک)|توقف ?پیامک(?: ?های)? ?تبلیغاتی)"""
private const val arabicOptOut = """(?:ل)?[إا]لغاء ?(?:الاشتراک|اشتراک)"""
private const val englishOptOut = """(?:unsubscribe|opt[ -]?out)"""
private const val purpose = """(?:برای|جهت|به ?منظور)"""
private const val persianSend = """(?:ارسال(?: ?(?:کنید|نمایید))?|بفرستید|(?:پیامک|اس ?ام ?اس) ?(?:کنید|بزنید)|(?:پاسخ|جواب) ?دهید)"""
private const val sendAction = """(?:(?:را ?)?(?:ارسال ?(?:کنید|نمایید)|بفرستید|(?:پیامک|اس ?ام ?اس) ?(?:کنید|بزنید)|(?:پاسخ|جواب) ?دهید))"""
private const val arabicSend = """(?:[أا]رسل|رد(?: ?ب)?)"""
private const val englishSend = """(?:reply(?: ?with)?|text|send)"""
private const val value = """(?:1 1(?! ?[0-9])|[0-9]+|off(?:-[\p{L}\p{N}_-]+)?|stop|(?:https?://|www\.)[^\s]+)"""
private const val routeMarker = """(?:به(?: ?(?:سر ?شماره|شماره|کد))?|[إا]لی(?: ?الرقم)?|to(?: (?:the )?number)?)"""
private const val self = """(?:همین ?شماره|این ?شماره|this (?:number|sender)|هذا ?الرقم)"""
private const val targetValue = """(?:$self(?![\p{L}\p{N}])|[^\s،|؛!?؟]{1,64})"""
private const val routeValue = """$routeMarker[ :=،]{0,12}$targetValue"""
private val route = Regex("""^$routeGap(?:$sendAction$routeGap)?$routeMarker[ :=،]{0,12}($targetValue)?""")
private val sameSender = Regex(self)
private val replyAction = Regex("""^$contextGap$sendAction(?![\p{L}\p{N}])""")
private val domainSuffix = Regex("""^(?:[a-z][^\s،؛|]*|\.[a-z][^\s،؛|]*|/(?![0-9])[^\s،؛|]*)""")
private val numericContinuation = Regex("""^(?:[0-9]| ?[.,،٫/:-] ?[0-9]| ?[%٪])""")
private val continuedDestination = Regex("""^ +\+?[0-9]""")
private val nonInstructionPrefix = Regex(
    """$edge(?:عدم|تایید|تأیید|کد|رسید|پیگیری|درخواست|شماره(?: سفارش| پرداخت)?|وضعیت|موفقیت|سفارش|پرداخت|تراکنش|تمدید بسته)[ :=،]{0,16}$""",
)
private val nonInstructionTail = Regex("""^ +(?:لغو شد|کنسل شد|باطل شد|منقضی شد|به پایان رسید)(?!\p{L})""")
private val numericAmountContext = Regex(
    """^ +(?:ریال|تومان|درصد|مورد|سفارش|پرداخت|تراکنش|بسته|تمدید|کالا|قبض|پرواز|بلیط|صندلی|سانس|نفر|دقیقه|ساعت|روز|ماه|سال)(?!\p{L})""",
)
private val reverseServiceTail = Regex("""^ +(?:سفارش|پرداخت|تراکنش|بسته|تمدید|قبض|پرواز|بلیط|نوبت|خرید)(?!\p{L})""")
private val negativeInstruction = Regex("""(?:نفرستید|ارسال ?نکنید|پیامک ?نزنید|(?:پاسخ|جواب) ?ندهید|لا ?ترسل|(?:do not|don['’]t|never) +(?:send|text|reply))""")
private val optOutCue = Regex("""لغو|انصراف|توقف|لغاء|unsubscribe|opt[ -]?out""")
private val embeddedUrls = Regex("""(?:https?://|www\.)[^\s]+""")
private val repeatedShorthand = Regex("""^لغو$gap(?:[0-9]|off)""")

private val grammars = listOf(
    InstructionGrammar(
        Regex("""$edge(?:$purpose$gap)?$persianOptOut$gap($routeValue$gap(?=$persianSend|عدد|کد))?(?:$persianSend$gap)?(?:(?:عدد|کد)$gap)?($value)"""),
        commandGroup = 2,
    ),
    InstructionGrammar(
        Regex("""$edge(?:(?:$persianSend|عدد|کد)$gap){1,2}($value)$gap(?:را$gap)?$purpose$gap$persianOptOut"""),
        action = true, reverse = true,
    ),
    InstructionGrammar(
        Regex("""$edge$arabicOptOut$gap$arabicSend$gap(?:(?:الرقم|رقم)$gap)?($value)"""),
        action = true,
    ),
    InstructionGrammar(
        Regex("""$edge$arabicSend$gap(?:(?:الرقم|رقم)$gap)?($value)$gap$arabicOptOut"""),
        action = true, reverse = true,
    ),
    InstructionGrammar(
        Regex("""$edge(?:to$gap)?$englishOptOut$gap(?:$englishSend$gap)?($value)"""),
        action = true,
    ),
    InstructionGrammar(
        Regex("""$edge$englishSend$gap($value)$gap(?:to|for)$gap$englishOptOut(?!\p{L})"""),
        action = true, reverse = true,
    ),
    InstructionGrammar(
        Regex("""$edge(?:$persianOptOut|$englishOptOut)$gap(?:روی$gap|از ?طریق$gap|(?:click|open|use)$gap(?:the$gap)?)?(لینک|پیوند|link)(?!\p{L})"""),
        action = true,
    ),
)

private val confirmations = listOf(
    Regex("""^(?:مشترک گرامی[،,:]?\s*)?(?:لغو (?:عضویت|اشتراک) شما با موفقیت انجام شد|""" +
        """(?:عضویت|اشتراک) شما (?:با موفقیت )?لغو شد|شما با موفقیت لغو عضویت شدید|""" +
        """لغو پیامک(?: ?های)? تبلیغاتی با موفقیت انجام شد|دریافت پیامک(?: ?های)? تبلیغاتی برای شما غیرفعال شد)[.!؟… ]*$"""),
    Regex("""^تم [إا]لغاء اشتراکک(?: بنجاح)?[.!؟… ]*$"""),
    Regex("""^(?:you (?:have been|are now) (?:successfully )?unsubscribed|you(?:'ve|’ve) been (?:successfully )?unsubscribed)[.! ]*$"""),
)
