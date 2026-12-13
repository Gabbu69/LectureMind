package com.lecturemind.app.ai

object StudyTools {
    private val sourceLine = Regex("""Sources: p\d+s\d+(,\s*p\d+s\d+)*""")

    /** Use the saved headings so existing study sets and edited notes work offline. */
    fun topics(notes: String): List<StudySection> =
        notes.split(Regex("""(?m)^## """)).filter { it.isNotBlank() }.map { block ->
            val lines = block.trim().lines()
            val refs = lines.filter(sourceLine::matches).flatMap { it.drop(9).split(",").map(String::trim) }
            val text = lines.drop(1).filterNot(sourceLine::matches).joinToString("\n").trim()
            StudySection(lines.first(), text, refs.distinct())
        }

    fun plainText(notes: String) = notes.lines().filterNot(sourceLine::matches)
        .joinToString("\n") { it.removePrefix("## ") }.trim()

    fun pasted(text: String): List<Speech> {
        require(text.isNotBlank() && text.length <= 100000)
        val paragraphs = text.trim().split(Regex("""\n\s*\n"""))
        return paragraphs.flatMap { it.trim().chunked(3500) }.filter { it.isNotBlank() }
            .mapIndexed { index, paragraph -> Speech("p0s$index", 0, 0, paragraph) }
    }

    private val word = Regex("""[\p{L}][\p{L}\p{M}\d-]{3,}""")
    private val stopWords = ("this that these those from with have were will when where what about because their " +
        "there into also which they them your then only each unclear para isang nito natin hindi " +
        "kaya kung nila sang sine gikan aron kini bisan niya kang dapat tungod pinaagi wala mayroong dinhi")
        .split(" ").toSet()

    /** Extract sentences across the full recording without generating new claims. */
    fun offline(sources: List<Speech>): StudyContent {
        val lines = sources.flatMap { speech ->
            speech.text.split(Regex("""(?<=[.!?])\s+|\n+""")).map { speech.id to it.trim() }
        }.filter { (_, text) -> text.length >= 15 && !text.contains("[unclear]", true) }
            .distinctBy { it.second.lowercase() }
        require(lines.isNotEmpty()) { "Add a clear sentence of at least 15 characters for offline review." }
        val tokens = lines.map { (_, text) ->
            word.findAll(text).map { it.value.lowercase() }.filterNot { it in stopWords }.distinct().toList()
        }
        val counts = tokens.flatten().groupingBy { it }.eachCount()
        val used = mutableSetOf<String>()
        val sections = mutableListOf<StudySection>()
        val review = mutableListOf<StudySection>()
        val questions = mutableListOf<Question>()
        for (group in lines.indices.toList().chunked((lines.size + 11) / 12)) {
            val best = group.maxBy { i ->
                tokens[i].filterNot { it in used }.map { counts.getValue(it) }.sortedDescending().take(4).sum()
            }
            val (id, text) = lines[best]
            val term = tokens[best].filterNot { it in used }.maxByOrNull { counts.getValue(it) }
            val exact = word.findAll(text).firstOrNull { it.value.equals(term, true) }
            val label = exact?.value ?: text.take(60)
            val refs = listOf(id)
            sections += StudySection(label, text, refs)
            if (term != null && exact != null && text.length in 25..450 && used.add(term)) {
                val gap = Regex("""(?<![\p{L}\d-])""" + Regex.escape(label) + """(?![\p{L}\d-])""", RegexOption.IGNORE_CASE)
                val prompt = gap.replace(text, "_____")
                review += StudySection(prompt, label + "\n" + text, refs)
                val others = counts.keys.filter { it != term && !text.contains(it, true) }.take(3)
                if (others.size == 3) {
                    val options = others.toMutableList()
                    val answer = (term.hashCode() and Int.MAX_VALUE) % 4
                    options.add(answer, term)
                    questions += Question(prompt, options, answer, text, refs)
                }
            } else review += StudySection(label, text, refs)
        }
        return StudyContent(sections, review, questions, false, "")
    }
}
