package com.nullcost.core.parser

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

internal data class DateMatch(
    val range: IntRange,
    val date: LocalDate?,
    val isInvalidDateLiteral: Boolean,
    val rawText: String,
)

internal enum class NonAmountKind {
    DATE,
    TIME,
    CARD_OR_ORDER_NUMBER,
    QUANTITY,
    BRAND_LITERAL,
}

internal data class NonAmountSpan(
    val range: IntRange,
    val kind: NonAmountKind,
    val rawText: String,
)

internal object ChatDateParser {
    private val FULL_ISO_DATE_REGEX = Regex(
        """(?<![\d¥￥.\-/])(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})(?!\d)""",
    )
    private val FULL_CN_DATE_REGEX = Regex(
        """(?<!\d)(\d{4})年(\d{1,2})月(\d{1,2})[日号]""",
    )
    private val SHORT_CN_DATE_REGEX = Regex(
        """(?<!\d)(\d{1,2})月(\d{1,2})[日号]""",
    )
    private val SHORT_NUMERIC_DATE_REGEX = Regex(
        """(?<![\d¥￥.\-/])(0?[1-9]|1[0-2])[-/](0?[1-9]|[12]\d|3[01])(?![\d./\-元块毛角分])""",
    )
    private val RELATIVE_WEEKDAY_REGEX = Regex(
        """(上周|上星期|上礼拜|本周|这周|本星期|这星期|本礼拜|这礼拜)([一二三四五六日天])""",
    )
    private val RELATIVE_DAY_REGEX = Regex(
        """大前天|大前日|前天|前日|前晚|昨天|昨日|昨晚|昨早|昨儿|今天|今日|当天|明天|明日""",
    )

    private val TIME_COLON_REGEX = Regex(
        """(?<!\d)([01]?\d|2[0-3]):([0-5]\d)(?::([0-5]\d))?(?!\d)""",
    )
    private const val TIME_PERIOD_PREFIX = """(?:早上|上午|中午|下午|傍晚|晚上|凌晨|夜里)"""
    private val TIME_CN_REGEX = Regex(
        """(?:$TIME_PERIOD_PREFIX)?(?<!\d)([01]?\d|2[0-3])点(?:半|[0-5]\d分?|[0-5]?\d分|钟|整|(?![\d赞击餐菜心评头]))""",
    )
    private val CARD_OR_ORDER_REGEX = Regex(
        """(?:尾号|后四位|后4位|卡号|单号|订单号)\s*\d{2,12}""",
    )
    private val QUANTITY_UNITS = listOf(
        "个月", "个人", "公里", "千米", "小时", "分钟",
        "km", "kg", "ml", "mg",
        "杯", "斤", "两", "箱", "份", "瓶", "碗", "袋", "件",
        "张", "根", "条", "双", "串", "只", "颗", "粒",
        "片", "罐", "桶", "听", "把", "位", "晚", "秒",
        "个", "台(?!球)", "米(?!线|饭|粉|酒)",
        "盒(?!马)", "套(?!餐)", "支(?!付|出)", "本(?!周|月|人|地|来|身)",
        "包(?!子|括|邮)", "次(?!日)", "人(?!情|民|均)", "天(?!猫|气)",
    ).joinToString("|")
    private val QUANTITY_REGEX = Regex(
        """(?<![\d¥￥.\-+])(\d+(?:\.\d+)?)(?:$QUANTITY_UNITS)(?![a-zA-Z\d])""",
        RegexOption.IGNORE_CASE,
    )
    private val BRAND_NUMERIC_REGEX = Regex(
        """(?<!\d)(?:7-?11|7-eleven|85度c|85°c|12306|999感冒灵)(?!\d)""",
        RegexOption.IGNORE_CASE,
    )

    fun findDateMatches(text: String, referenceDate: LocalDate): List<DateMatch> {
        val found = mutableListOf<DateMatch>()
        collectFullDates(text, FULL_ISO_DATE_REGEX, found)
        collectFullDates(text, FULL_CN_DATE_REGEX, found)
        collectShortDates(text, referenceDate, found)
        collectRelativeWeekdays(text, referenceDate, found)
        collectRelativeDays(text, referenceDate, found)
        return found.sortedBy { it.range.first }
    }

    fun findNonAmountSpans(text: String, dateMatches: List<DateMatch>): List<NonAmountSpan> {
        val spans = mutableListOf<NonAmountSpan>()
        for (date in dateMatches) {
            spans.add(NonAmountSpan(date.range, NonAmountKind.DATE, date.rawText))
        }
        collectPatternSpans(text, BRAND_NUMERIC_REGEX, NonAmountKind.BRAND_LITERAL, spans)
        collectPatternSpans(text, TIME_COLON_REGEX, NonAmountKind.TIME, spans)
        collectPatternSpans(text, TIME_CN_REGEX, NonAmountKind.TIME, spans)
        collectPatternSpans(text, CARD_OR_ORDER_REGEX, NonAmountKind.CARD_OR_ORDER_NUMBER, spans)
        collectPatternSpans(text, QUANTITY_REGEX, NonAmountKind.QUANTITY, spans)
        return spans.sortedBy { it.range.first }
    }

    private fun collectFullDates(text: String, regex: Regex, sink: MutableList<DateMatch>) {
        for (match in regex.findAll(text)) {
            buildFullDateMatch(match, sink)?.let(sink::add)
        }
    }

    private fun buildFullDateMatch(match: MatchResult, existing: List<DateMatch>): DateMatch? {
        val year = match.groupValues[1].toIntOrNull()
        val month = match.groupValues[2].toIntOrNull()
        val day = match.groupValues[3].toIntOrNull()
        val usable = year != null &&
            month != null &&
            day != null &&
            year in 1900..2100 &&
            !overlapsAnyDate(match.range, existing)
        return if (!usable) {
            null
        } else {
            val validDate = tryBuildDate(year!!, month!!, day!!)
            DateMatch(
                range = match.range,
                date = validDate,
                isInvalidDateLiteral = validDate == null,
                rawText = match.value,
            )
        }
    }

    private fun collectShortDates(
        text: String,
        referenceDate: LocalDate,
        sink: MutableList<DateMatch>,
    ) {
        for (match in SHORT_CN_DATE_REGEX.findAll(text)) {
            buildShortDateMatch(match, referenceDate.year, sink)?.let(sink::add)
        }
        for (match in SHORT_NUMERIC_DATE_REGEX.findAll(text)) {
            val isUnambiguousHeader = (text.substring(0, match.range.first) + text.substring(match.range.last + 1))
                .replace(Regex("""[:：,，\s]"""), "")
                .isEmpty()
            val isConvenienceStoreBrand = match.value == "7-11" && !isUnambiguousHeader
            if (!isConvenienceStoreBrand) {
                buildShortDateMatch(match, referenceDate.year, sink)?.let(sink::add)
            }
        }
    }

    private fun buildShortDateMatch(
        match: MatchResult,
        year: Int,
        existing: List<DateMatch>,
    ): DateMatch? {
        val month = match.groupValues[1].toIntOrNull()
        val day = match.groupValues[2].toIntOrNull()
        val usable = month != null && day != null && !overlapsAnyDate(match.range, existing)
        return if (!usable) {
            null
        } else {
            val validDate = tryBuildDate(year, month!!, day!!)
            DateMatch(
                range = match.range,
                date = validDate,
                isInvalidDateLiteral = validDate == null,
                rawText = match.value,
            )
        }
    }

    private fun collectRelativeWeekdays(
        text: String,
        referenceDate: LocalDate,
        sink: MutableList<DateMatch>,
    ) {
        val mondayOfThisWeek = referenceDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        for (match in RELATIVE_WEEKDAY_REGEX.findAll(text)) {
            buildRelativeWeekdayMatch(match, mondayOfThisWeek, sink)?.let(sink::add)
        }
    }

    private fun buildRelativeWeekdayMatch(
        match: MatchResult,
        mondayOfThisWeek: LocalDate,
        existing: List<DateMatch>,
    ): DateMatch? {
        val prefix = match.groupValues[1]
        val dayOfWeek = match.groupValues[2].firstOrNull()?.let(::parseChineseDayOfWeek)
        val usable = dayOfWeek != null && !overlapsAnyDate(match.range, existing)
        return if (!usable) {
            null
        } else {
            val weekStart = if (prefix.startsWith("上")) mondayOfThisWeek.minusWeeks(1) else mondayOfThisWeek
            val targetDate = weekStart.plusDays((dayOfWeek!!.value - 1).toLong())
            DateMatch(
                range = match.range,
                date = targetDate,
                isInvalidDateLiteral = false,
                rawText = match.value,
            )
        }
    }

    private fun collectRelativeDays(
        text: String,
        referenceDate: LocalDate,
        sink: MutableList<DateMatch>,
    ) {
        for (match in RELATIVE_DAY_REGEX.findAll(text)) {
            if (overlapsAnyDate(match.range, sink)) continue
            val offsetDays = when (match.value) {
                "大前天", "大前日" -> -3L
                "前天", "前日", "前晚" -> -2L
                "昨天", "昨日", "昨晚", "昨早", "昨儿" -> -1L
                "明天", "明日" -> 1L
                else -> 0L
            }
            sink.add(
                DateMatch(
                    range = match.range,
                    date = referenceDate.plusDays(offsetDays),
                    isInvalidDateLiteral = false,
                    rawText = match.value,
                ),
            )
        }
    }

    private fun collectPatternSpans(
        text: String,
        regex: Regex,
        kind: NonAmountKind,
        sink: MutableList<NonAmountSpan>,
    ) {
        for (match in regex.findAll(text)) {
            val overlaps = sink.any { rangesOverlap(it.range, match.range) }
            if (!overlaps) {
                sink.add(NonAmountSpan(match.range, kind, match.value))
            }
        }
    }

    private fun tryBuildDate(year: Int, month: Int, day: Int): LocalDate? {
        val valid = year in 1900..2100 &&
            month in 1..12 &&
            day in 1..YearMonth.of(year, month).lengthOfMonth()
        return if (valid) LocalDate.of(year, month, day) else null
    }

    private fun parseChineseDayOfWeek(ch: Char): DayOfWeek? = when (ch) {
        '一' -> DayOfWeek.MONDAY
        '二' -> DayOfWeek.TUESDAY
        '三' -> DayOfWeek.WEDNESDAY
        '四' -> DayOfWeek.THURSDAY
        '五' -> DayOfWeek.FRIDAY
        '六' -> DayOfWeek.SATURDAY
        '日', '天' -> DayOfWeek.SUNDAY
        else -> null
    }

    private fun overlapsAnyDate(range: IntRange, existing: List<DateMatch>): Boolean =
        existing.any { rangesOverlap(it.range, range) }

    internal fun rangesOverlap(a: IntRange, b: IntRange): Boolean =
        a.first <= b.last && b.first <= a.last
}
