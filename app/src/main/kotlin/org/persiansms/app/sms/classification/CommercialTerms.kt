package org.persiansms.app.sms.classification

internal object CommercialTerms {
    private const val PERCENT_NUMBER = """[0-9]{1,3}(?:[.٫,][0-9]{1,2})?"""
    private const val PERCENT_EXPRESSION = """[（(] *$PERCENT_NUMBER(?: *[+＋] *$PERCENT_NUMBER){1,2} *[）)]"""
    const val MONEY = """(?:[0-9]{1,3}(?:[.,،٬ ][0-9]{3}){1,4}|[0-9]{1,13})(?:[.٫][0-9]{1,2})?"""
    private const val SCALE = """(?:هزار|میلیون|میلیارد)"""
    private const val WRITTEN_AMOUNT = """(?:یک|دو|سه|چهار|پنج|ده|صد) $SCALE"""
    const val PRICE = """(?:$MONEY *$SCALE?|$WRITTEN_AMOUNT) *(?:تومان(?:ی)?|تومن(?:ی)?|ریال)"""
    const val VALUE = """(?:$PRICE|$MONEY *(?:$SCALE(?:ی)?|م)|$WRITTEN_AMOUNT)"""
    const val PERCENT = """(?:(?:$PERCENT_NUMBER|$PERCENT_EXPRESSION) *(?:[%٪]|درصد(?:ی)?)|[%٪] *(?:$PERCENT_NUMBER|$PERCENT_EXPRESSION))"""
    const val LINK_POINTER = """(?:👇|👈|👉|⬇|🔗|🌐)[🏻🏼🏽🏾🏿]?"""
}
