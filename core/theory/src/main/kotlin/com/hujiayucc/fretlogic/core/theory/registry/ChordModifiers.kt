package com.hujiayucc.fretlogic.core.theory.registry

import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import com.hujiayucc.fretlogic.core.theory.model.Interval

/** Read explicit additions, alterations and omissions on a known chord quality. */
internal object ChordModifiers {
    private const val token = "(?:add[b#]?(?:13|11|9|6|4|2)|(?:no|omit)(?:13|11|9|5|3)|[b#](?:13|11|9|5))"
    private val modifier = Regex(token, RegexOption.IGNORE_CASE)
    private val group = Regex("""(?:$token|\(\s*$token(?:\s*,?\s*$token)*\s*\))+""", RegexOption.IGNORE_CASE)
    private val natural = mapOf(2 to 2, 4 to 5, 5 to 7, 6 to 9, 9 to 2, 11 to 5, 13 to 9)

    fun resolve(suffix: String, registered: (String) -> ChordQualitySpec?): ChordQualitySpec? {
        val first = modifier.find(suffix) ?: return null
        val prefix = suffix.substring(0, first.range.first).trimEnd()
        val baseName = prefix.removeSuffix("(").trimEnd()
        val base = registered(baseName) ?: return null
        val changes = suffix.substring(baseName.length).trimStart()
        if (!group.matches(changes)) return null

        val omit = mutableSetOf<Int>()
        val replace = mutableSetOf<Int>()
        val add = linkedSetOf<Interval>()
        val names = modifier.findAll(changes).map { it.value.lowercase().replace("omit", "no") }.distinct().toList()
        for (name in names) {
            val degree = name.takeLastWhile(Char::isDigit).toInt()
            if (name.startsWith("no")) {
                if (base.allIntervals().none { it.degree == degree }) return null
                omit += degree
                continue
            }
            val tone = name.removePrefix("add")
            val alteration = when (tone.first()) { 'b' -> -1; '#' -> 1; else -> 0 }
            if (name == tone) replace += degree
            add += Interval((natural.getValue(degree) + alteration).mod(12), (degree - 1).mod(7), tone)
        }
        if (add.any { it.degree in omit }) return null
        val removed = omit + replace
        val required = (base.requiredIntervals.filterNot { it.degree in removed } + add).distinct()
        val requiredPitches = required.mapTo(mutableSetOf(), Interval::semitones)
        val optional = base.optionalIntervals.filterNot { it.degree in removed || it.semitones in requiredPitches }
        if (required.size + optional.size < 2) return null
        val name = base.suffix + names.joinToString(",", "(", ")")
        return ChordQualitySpec("modified:${base.id}:${names.joinToString(",")}", suffix = name,
            requiredIntervals = required, optionalIntervals = optional)
    }

    private val Interval.degree: Int get() = label.takeLastWhile(Char::isDigit).toIntOrNull() ?: (diatonicSteps.mod(7) + 1)
}
