package com.forsa.flyace

import kotlin.math.sqrt

data class PatternReport(
    val sampleSize: Int,
    val mean: Double,
    val median: Double,
    val p90: Double,
    val below2Rate: Double,
    val above5Rate: Double,
    val longestBelow2Run: Int,
    val lag1Correlation: Double?,
    val warning: String
)

object AnalysisEngine {
    fun analyze(input: List<Double>): PatternReport? {
        val values = input.filter { it.isFinite() && it >= 1.0 }.asReversed()
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        fun quantile(p: Double): Double {
            val index = ((sorted.size - 1) * p).toInt().coerceIn(0, sorted.lastIndex)
            return sorted[index]
        }
        val mean = values.average()
        val below = values.count { it < 2.0 }
        val above = values.count { it >= 5.0 }
        var run = 0
        var longest = 0
        values.forEach {
            if (it < 2.0) { run++; longest = maxOf(longest, run) } else run = 0
        }
        val correlation = if (values.size >= 3) {
            val left = values.dropLast(1)
            val right = values.drop(1)
            val lm = left.average()
            val rm = right.average()
            val numerator = left.indices.sumOf { (left[it] - lm) * (right[it] - rm) }
            val ld = left.sumOf { (it - lm) * (it - lm) }
            val rd = right.sumOf { (it - rm) * (it - rm) }
            val denom = sqrt(ld * rd)
            if (denom > 0.0) numerator / denom else null
        } else null
        return PatternReport(
            values.size, mean, quantile(0.5), quantile(0.9),
            below.toDouble() / values.size, above.toDouble() / values.size,
            longest, correlation,
            "الإحصاءات تصف النتائج السابقة فقط؛ لا تثبت وجود نمط قابل للتنبؤ ولا تضمن نتيجة الجولة التالية."
        )
    }

    fun format(report: PatternReport): String {
        val corr = report.lag1Correlation?.let { String.format(java.util.Locale.US, "%.2f", it) } ?: "غير كافٍ"
        return "تحليل آخر ${report.sampleSize} جولة" +
            "\nالمتوسط: ${fmt(report.mean)}x | الوسيط: ${fmt(report.median)}x | المئين 90: ${fmt(report.p90)}x" +
            "\nأقل من 2x: ${pct(report.below2Rate)} | 5x فأكثر: ${pct(report.above5Rate)}" +
            "\nأطول سلسلة متتالية أقل من 2x: ${report.longestBelow2Run}" +
            "\nارتباط الجولة بالتي تليها (Lag-1): $corr" +
            "\n${report.warning}"
    }
    private fun fmt(v: Double) = String.format(java.util.Locale.US, "%.2f", v)
    private fun pct(v: Double) = String.format(java.util.Locale.US, "%.1f%%", v * 100.0)
}
