// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.wiki

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.WikiStrings
import java.time.LocalDate

// Pure. fix-wiki-followups-143 (phone-142-everyday-c 5-6, tester-wiki-143): a follow-up on the copy's last answer keeps its
// subject, as FollowUps keeps "it" for a timer. Each reply from the copy is kept ([Said]: the article, the person, the place
// and the date it named); "she", "he", « elle », « il » (with a person's verb) mean the person it named while every turn since was about them;
// "it", "that", "there", "they", « ça », « là-bas », « ils » mean its article or its place only right after it: a timer or a
// note in between ends them, and "Who wrote it?" then asks which article ([Ask.Which]). Ages and spans are counted here
// from the article's dates (WikiDates), never by the model.
object WikiFollow {
    /** A reply from the copy: [subject] the article asked about, and the [person], [place], [date] and [work] it named. */
    data class Said(val replyId: String, val subject: String, val person: String?, val place: String?, val date: WikiDates.Day?, val work: String?, val lang: String)

    enum class At { NOW, DEATH, PUBLICATION, ALIVE }

    sealed class Ask {
        /** The copy's lookup of [subject], with [question] in full for the model. */
        data class Look(val question: String, val subject: String) : Ask()
        /** [person]'s age [at] a time, from their article's dates (and [work]'s, for its publication). */
        data class Age(val person: String, val at: At, val work: String?, val lang: String) : Ask()
        /** How long ago [from] was, for [subject]. */
        data class Span(val subject: String, val from: WikiDates.Day, val lang: String) : Ask()
        /** "It" names nothing the copy answered: Robot asks which article, and looks nothing up. */
        data class Which(val lang: String) : Ask()
    }

    private const val P = "(?:she|he)"
    private const val PF = "(?:elle|il)"
    private val AGE_NOW = Regex("^how old would $P be(?: now| today)?$|^how old is $P(?: now| today)?$|^quel [âa]ge a[- ]t[- ]$PF(?: aujourd'hui| maintenant)?$|^quel [âa]ge (?:aurait[- ]$PF|$PF aurait)(?: aujourd'hui| maintenant)?$") // l10n: not text (a pattern)
    private val ALIVE = Regex("^is $P (?:still )?(?:alive|living)$|^(?:est[- ]$PF|$PF est) (?:toujours |encore )?(?:en vie|vivante?)$") // l10n: not text (a pattern)
    private val AGE_DEATH = Regex("^how old was $P when $P died$|^at what age did $P die$|^quel [âa]ge avait[- ]$PF (?:[àa] sa mort|[àa] son d[ée]c[èe]s|quand $PF est morte?)$") // l10n: not text (a pattern)
    private val AGE_OUT = Regex("^how old was $P (?:when|wehn|whn) (.+)$|^quel [âa]ge avait[- ]$PF (.+)$") // l10n: not text (a pattern)
    private val OUT = Regex("came out|come out|published|publish|released|wrote|written|painted|parution|publi[ée]|paru|sorti|[ée]crit|peint") // l10n: not text (a pattern)
    private val AGE_NAMED = Regex("^how old was (.+?) (?:when|wehn) (.+?) (?:came out|was published|was released|appeared)$|^quel [âa]ge avait (.+?) (?:[àa] la parution d(?:e |e la |u |')|[àa] la sortie d(?:e |u |'))(.+)$") // l10n: not text (a pattern)
    private val AGO = Regex("^how long ago (?:was|did) (.+?)(?: happen)?$|^how many years ago (?:was|did) (.+?)(?: happen)?$|^(?:ça|ca|cela) fait combien de temps$|^il y a combien (?:d'ann[ée]es|de temps)$|^c'[ée]tait il y a combien de temps$") // l10n: not text (a pattern)
    private val IT = Regex("(?<![\\p{L}'])(?:it|its|that|they|them|their|[çc]a|cela|ils|elles)(?![\\p{L}])", RegexOption.IGNORE_CASE)
    private val THERE = Regex("(?<![\\p{L}'])(?:there|l[àa][- ]bas)(?![\\p{L}])", RegexOption.IGNORE_CASE)
    private val PERSON = Regex("(?<![\\p{L}'])(?:she|he|her|him|his|hers|elle|sa|son|ses)(?![\\p{L}])", RegexOption.IGNORE_CASE)
    // fix-wiki-review-143 (3): « elle », « sa », « son », « ses » name things too (la tour, sa hauteur): a person only with a
    // person's verb, or when the copy's last answer isn't right before; English "she", "he" always mean a person.
    private val PERSON_EN = Regex("(?<![\\p{L}'])(?:she|he|her|him|his|hers)(?![\\p{L}])", RegexOption.IGNORE_CASE)
    private val PERSON_FR = Regex("(?<![\\p{L}'])(?:elle|sa|son|ses)(?![\\p{L}])", RegexOption.IGNORE_CASE)
    // fix-wiki-review-143 (4): "which article?" only for a question about a work ("Who wrote it?", "When was it published?").
    private val WORK = Regex("wrote|written|writer|author|published|publish|released|came out|painted|painter|built|composed|directed|invented|designed|parution|publi[ée]|paru|sorti|[ée]crit|auteur|peint|construit|compos[ée]|r[ée]alis[ée]|invent[ée]") // l10n: not text (a pattern)
    // fix-wiki-review-143 (1, 2): "Who was Marie Curie?" is about Marie Curie herself; a reply that says "She was", "born",
    // « née le » is about a person, so its article is the person "she" means next.
    private val WHO_BE = Regex("^(?:who|qui) (?:was|is|were|est|[ée]tait) (?!(?:the|a|an|le|la|les|un|une|l')(?![\\p{L}]))") // l10n: not text (a pattern)
    private val LIFE = Regex("(?:^|[.!?] )(?:She|He) |(?<![\\p{L}])(?:was born|born on|born in|died on|died in|n[ée]e? le|n[ée]e? en|morte? le|d[ée]c[ée]d[ée]e? le)(?![\\p{L}])") // l10n: not text (a pattern)
    private val IL = Regex("(?<![\\p{L}'])il(?![\\p{L}])", RegexOption.IGNORE_CASE)
    private val PERSON_VERB = Regex("(?<![\\p{L}])(?:n[ée]e?|morte?|d[ée]c[ée]d[ée]e?|vivait|habitait|mesurait|pesait|mari[ée]e?|[ée]pous[ée]|grandi|[âa]ge)(?![\\p{L}])", RegexOption.IGNORE_CASE)
    private val NOW = Regex("\\s+(?:now|today|maintenant|aujourd'hui|en ce moment)$", RegexOption.IGNORE_CASE)
    private val WHO = Regex("^(?:who|qui)(?![\\p{L}])", RegexOption.IGNORE_CASE)
    private val JOIN = setOf("da", "de", "di", "del", "van", "von", "of", "du", "la", "le", "der") // l10n: not text (words matched)
    private val NOT_NAME = setOf("she", "he", "it", "the", "they", "his", "her", "its", "il", "elle", "le", "la", "les", "yes", "no", "non", "oui", "from", "selon",
        "wikipedia", "wikipédia", "a", "an", "in", "on", "un", "une", "ce", "c'est", "en", "à", "au", "when", "where") // l10n: not text (words matched)
    private val INITIAL = Regex("^(?:\\p{Lu}\\.)+$")
    private const val PUNCT = ",;:()[].!?«»\"“”"
    private val MONTHS = Regex("(?i)^(?:january|february|march|april|may|june|july|august|september|october|november|december|janvier|f[ée]vrier|mars|avril|mai|juin|juillet|ao[ûu]t|septembre|octobre|novembre|d[ée]cembre)$")

    // fix-review-143-rc2-b (2): a turn that brings up someone else ends "she": a name, "my friend", « ma sœur », a message read.
    private val OTHERS = Regex("(?<![\\p{L}])(?:she|he|her|him|his|hers|elle|lui|friends?|sister|brother|mom|mum|mother|dad|father|wife|husband|son|daughter|kids?|boss|cousin|aunt|uncle|grandma|grandpa|grandmother|grandfather|neighbou?r|girlfriend|boyfriend|partner|colleague|coworker|someone|somebody|message|messages|texted|texts?|email|e-mail|amie?s?|s(?:œ|oe)ur|fr[èe]re|m[èe]re|p[èe]re|maman|papa|femme|mari|fils|fille|enfants?|patron(?:ne)?|cousine|tante|oncle|voisine?|copain|copine|coll[èe]gue|quelqu'un|courriel|texto|sms|grand-m[èe]re|grand-p[èe]re)(?![\\p{L}])", RegexOption.IGNORE_CASE) // l10n: not text (a pattern)
    private val NOT_A_NAME = Regex("(?i)^(?:i|i'm|i'll|i've|i'd|ok|okay|robot|wikipedia|wikipédia|monday|tuesday|wednesday|thursday|friday|saturday|sunday|lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche)$") // l10n: not text (words matched)

    // fix-review-143-rc2-d (1): a sentence's first word is a name when a verb follows it ("Alex is coming over", « Alex arrive
    // bientôt »); a capital at a sentence's start alone (When, Où, Set) isn't one. Parakeet writes names with their capital.
    private val FIRST_NOT = Regex("(?i)^(?:hey|hi|and|but|wait|oh|well|now|et|mais|attends|bon|dis|h[ée]|eh|when|where|what|who|whom|whose|why|how|which|is|was|are|were|will|would|does|did|do|can|could|should|has|have|had|let|this|these|those|that|there|here|today|tomorrow|tonight|everything|nothing|something|anything|everyone|nobody|one|so|then|also|please|memory|timer|alarm|reminder|note|list|weather|quand|o[ùu]|quel|quelle|quels|quelles|qui|que|quoi|comment|combien|pourquoi|est-ce|[çc]a|cela|ce|ceci|on|tout|rien|demain|ici|alors|donc|m[ée]moire|minuterie|alarme|rappel|liste|m[ée]t[ée]o)$") // l10n: not text (words matched)
    private val NAME_VERB = Regex("(?i)^(?:is|was|will|has|had|says|said|wants|wanted|just|called|calls|texted|asked|told|came|comes|arrives|arrived|gets|got|needs|can|could|would|should|might|may|isn't|wasn't|won't|est|[ée]tait|sera|avait|aura|arrive|arrivera|vient|viendra|va|ira|dit|veut|voulait|passe|passera|revient|rentre|part|m'a|appelle|appelait)$") // l10n: not text (words matched)

    /** True when [text], a turn's words or Robot's reply, brings up a person other than [kept]: a name, a relation, a message. */
    fun bringsUp(text: String, kept: String): Boolean = OTHERS.containsMatchIn(text) || namesSomeone(text, kept)

    /** True when [text] names someone other than [kept]: a capitalized word past a sentence's first, or a first one a verb follows. */
    private fun namesSomeone(text: String, kept: String): Boolean {
        val keptWords = kept.lowercase().split(' ').toSet()
        fun other(w: String) = w.isNotEmpty() && w[0].isUpperCase() && !MONTHS.matches(w) && !NOT_A_NAME.matches(w) && w.lowercase() !in NOT_NAME && w.lowercase() !in keptWords
        return text.split(Regex("(?<=[.!?:;])\\s+")).any { sentence ->
            // fix-phone-143-rc3-c (FU-7): a lone opening quote (« Quel âge … ») is no word, so "Quel" stays the sentence's first.
            val ws = sentence.trim().split(Regex("\\s+")).map { it.trim { c -> c in PUNCT || c == '\'' } }.filter { it.isNotEmpty() }
            val first = ws.firstOrNull().orEmpty().replace('’', '\'')
            val base = first.removeSuffix("'s")
            ws.drop(1).any(::other) || other(base) && !FIRST_NOT.matches(base) &&
                (base != first || NAME_VERB.matches(ws.getOrNull(1).orEmpty().replace('’', '\'')))
        }
    }

    private fun norm(q: String) = WikiRoute.unquote(WikiRoute.unquote(q).replace('’', '\'').replace(Regex("\\s+"), " ").trimEnd('?', '!', '.', ' ')).lowercase()

    /** The last [Said] whose turn is still in the conversation, newest last; [lastIsWiki]: Robot's last reply was the copy's; [lastActed]: it did something (a timer, a note);
     *  [since]: the words of each turn and reply after the last [Said]'s, oldest first, or null when they aren't known. */
    fun ask(question: String, said: List<Said>, lastIsWiki: Boolean, lastActed: Boolean, since: List<String>? = null): Ask? {
        val q = norm(question)
        val lang = WikiRoute.lang(question)
        AGE_NAMED.find(q)?.let { m ->
            val g = m.groupValues
            val (who, what) = if (g[1].isNotEmpty()) g[1] to g[2] else g[3] to g[4]
            if (!PERSON.matches(who) && !IL.matches(who)) return Ask.Age(original(question, who), At.PUBLICATION, original(question, what), lang)
        }
        val last = said.lastOrNull()?.takeIf { lastIsWiki }
        // fix-review-143-rc2 (1, 4): "she" means the person only while every turn since was about them: Robot's last reply
        // was the copy's and kept that person. A chat, a timer, a note or an answer about a thing (« la tour Eiffel ») ends it.
        // fix-review-143-rc2-b (2): turns that bring up no one else (a timer, "how long is left on it?", a list, a note) keep
        // her; one that brings up someone else, or turns not known, end it.
        val kept = if (lastIsWiki) last?.takeIf { it.person != null }
            else said.lastOrNull()?.takeIf { s -> s.person != null && since != null && since.none { bringsUp(it, s.person) } }
        // fix-review-143-rc2-d (1): someone named in this turn ("Alex is coming over, when will she get here?") is the one "she" means.
        // fix-review-143-rc2-e (1): only a name before "she" can be the one she means: "Was she born in Poland?", "Did she win
        // the Nobel Prize?", « Est-elle née en Pologne ? » name a place or a thing after her, and still follow her.
        val pronoun = listOfNotNull(PERSON.find(question), IL.find(question)).minOfOrNull { it.range.first }
        val other = (kept?.person ?: last?.subject)?.let { namesSomeone(pronoun?.let { question.substring(0, it) } ?: question, it) } == true
        val person = kept.takeUnless { other }
        // fix-wiki-review-143 (2): with no person kept, an age is still counted for the article just answered, never by the model.
        val p = if (other) null else person?.person ?: last?.subject
        if (p != null) {
            when {
                AGE_NOW.matches(q) -> return Ask.Age(p, At.NOW, null, lang)
                ALIVE.matches(q) -> return Ask.Age(p, At.ALIVE, null, lang)
                AGE_DEATH.matches(q) -> return Ask.Age(p, At.DEATH, null, lang)
            }
            AGE_OUT.find(q)?.let { m -> if (OUT.containsMatchIn(m.groupValues[1] + m.groupValues[2])) return Ask.Age(p, At.PUBLICATION, (person ?: last)?.work, lang) }
        }
        AGO.find(q)?.let { m ->
            val what = m.groupValues[1].ifEmpty { m.groupValues[2] }
            val s = if (what.isEmpty() || IT.matches(what)) last
                else said.lastOrNull { s -> s.date != null && what.split(' ').any { w -> w.length > 3 && s.subject.lowercase().contains(w) } }
            if (s?.date != null) return Ask.Span(s.subject, s.date, lang)
        }
        val asked = NOW.replace(question.trim().trimEnd('?', '!', '.', ' '), "")
        val personal = PERSON_EN.containsMatchIn(q) || (PERSON_FR.containsMatchIn(q) || IL.containsMatchIn(q)) && PERSON_VERB.containsMatchIn(q) ||
            PERSON_FR.containsMatchIn(q) && last == null
        if (personal && person != null) return Ask.Look(fill(asked, person.person!!), person.person)
        if (last != null && THERE.containsMatchIn(q) && last.place != null)
            return Ask.Look(THERE.replace(asked, if (lang == "fr") "de ${last.place}" else "of ${last.place}"), last.place) // l10n: not text (the model reads it)
        if (last != null && (IT.containsMatchIn(q) || !other && (IL.containsMatchIn(q) || PERSON.containsMatchIn(q)))) return Ask.Look(fill(asked, last.subject), last.subject)
        // "Who wrote it?" after a timer or a note: a question of fact about "it" names nothing written or published.
        val subject = WikiRoute.subject(question)
        if (lastActed && !q.startsWith("how") && WORK.containsMatchIn(q) && subject != null && IT.containsMatchIn(subject) && WikiRoute.check(question) == WikiRoute.Verdict.OTHER) return Ask.Which(lang)
        return null
    }

    /** [part] as you wrote it in [question] (its capitals), found case-blind. */
    private fun original(question: String, part: String): String {
        val src = question.replace('’', '\'')
        val i = src.lowercase().indexOf(part)
        return (if (i >= 0) src.substring(i, i + part.length) else part).trim()
    }

    private val ANY = Regex("(?<![\\p{L}'])(?:she|he|her|him|his|it|its|that|they|them|their|elle|il|ils|[çc]a|cela)(?![\\p{L}])", RegexOption.IGNORE_CASE)
    private fun fill(question: String, name: String) = ANY.replaceFirst(question, Regex.escapeReplacement(name))

    /** The names in [reply] (runs of capitalized words, "Leonardo da Vinci"), its month line and [subject]'s words left out. */
    fun names(reply: String, subject: String): List<String> {
        val body = reply.substringBefore("From Wikipedia").substringBefore("Selon Wikipédia") // l10n: not text (the month line, cut)
        val out = mutableListOf<String>()
        var run = mutableListOf<String>()
        fun end() { while (run.isNotEmpty() && run.last().lowercase() in JOIN) run.removeAt(run.size - 1); if (run.isNotEmpty()) out += run.joinToString(" "); run = mutableListOf() }
        // A comma, a bracket or a stop ends a name: "Clifton (now New London), Prince Edward Island" holds three.
        for (raw in body.split(Regex("\\s+"))) {
            // fix-review-143-rc2 (2): an initial's stop ("L. M. Montgomery") is part of the name, never its end.
            if (INITIAL.matches(raw)) { run += raw; continue }
            val w = raw.trim { it in PUNCT }
            if (w.isEmpty()) { end(); continue }
            if (raw.first() in PUNCT) end()
            val cap = w[0].isUpperCase() && w.lowercase() !in NOT_NAME && !MONTHS.matches(w)
            when {
                cap -> run += w
                run.isNotEmpty() && w.lowercase() in JOIN -> run += w
                else -> end()
            }
            if (raw.last() in PUNCT) end()
        }
        end()
        val s = subject.lowercase()
        return out.filter { !s.contains(it.lowercase()) }
    }

    /** What a reply from the copy keeps for the turns after it: [asked] the question it answered, [subject] its article. */
    fun said(replyId: String, asked: String, subject: String, reply: String, prior: Said?, follow: Ask? = null): Said {
        val lang = WikiRoute.lang(asked)
        val names = names(reply, subject)
        val person = when {
            follow is Ask.Age -> follow.person
            follow is Ask.Look && follow.subject == prior?.person -> follow.subject
            WHO_BE.containsMatchIn(norm(asked)) -> subject
            WHO.containsMatchIn(norm(asked)) -> names.firstOrNull { it.contains(' ') } ?: names.firstOrNull()
            follow == null && LIFE.containsMatchIn(reply.substringBefore("From Wikipedia").substringBefore("Selon Wikipédia")) -> subject // l10n: not text (the month line, cut)
            else -> prior?.person?.takeIf { follow != null }
        }
        val date = (follow as? Ask.Span)?.from ?: WikiDates.all(reply.substringBefore("From Wikipedia").substringBefore("Selon Wikipédia")).firstOrNull() // l10n: not text (the month line, cut)
        return Said(replyId, subject, person, names.lastOrNull { it != person }, date, if (subject != person) subject else prior?.work, lang)
    }

    /** The reply to an age or a span, counted from the article's dates in [copies], with the copy's month line; can't tell without them. */
    fun dated(a: Ask, copies: List<WikiCopy>, today: LocalDate): String? {
        val lang = when (a) { is Ask.Age -> a.lang; is Ask.Span -> a.lang; else -> return null }
        val copy = copies.firstOrNull { it.lang == lang } ?: copies.firstOrNull() ?: return null
        val langs = Langs.of(Lang.of(lang))
        fun page(name: String) = copy.titles(name, 3).firstNotNullOfOrNull { copy.article(it.path) }?.let { WikiDates.text(it.html) }
        fun d(x: WikiDates.Day) = WikiDates.said(x, lang)
        fun n(r: IntRange) = WikiDates.count(r, lang)
        // fix-wiki-review-143 (6): a count below 0 (a date read wrong) is never said.
        fun ok(r: IntRange) = r.first >= 0
        val line = when (a) {
            // fix-wiki-review-143 (5): the date is the article's own, the one in its year the reply named; none there, can't tell.
            is Ask.Span -> page(a.subject)?.let(WikiDates::all)?.filter { it.year == a.from.year }
                ?.let { ds -> ds.firstOrNull { it == a.from } ?: ds.maxByOrNull { (if (it.month != null) 1 else 0) + (if (it.day != null) 1 else 0) } }
                ?.takeIf { ok(WikiDates.years(it, WikiDates.today(today))) }
                ?.let { from -> WikiStrings.ago("years" to n(WikiDates.years(from, WikiDates.today(today))), "date" to d(from)) }
                ?: WikiStrings.noDates("subject" to a.subject)
            is Ask.Age -> {
                val life = page(a.person)?.let(WikiDates::lifespan)
                val (born, died) = life ?: (null to null)
                when {
                    born == null || died != null && !ok(WikiDates.years(born, died)) || !ok(WikiDates.years(born, WikiDates.today(today))) -> WikiStrings.noDates("subject" to a.person)
                    a.at == At.PUBLICATION -> {
                        val out = a.work?.let(::page)?.let(WikiDates::published)
                        if (out == null || !ok(WikiDates.years(born, out))) WikiStrings.noDates("subject" to (a.work ?: a.person))
                        else WikiStrings.ageOut("person" to a.person, "age" to n(WikiDates.years(born, out)), "work" to a.work, "date" to d(out))
                    }
                    died != null && a.at == At.ALIVE -> WikiStrings.notAlive("person" to a.person, "date" to d(died), "age" to n(WikiDates.years(born, died)))
                    died != null -> WikiStrings.diedAt("person" to a.person, "date" to d(died), "age" to n(WikiDates.years(born, died)))
                    a.at == At.NOW -> WikiStrings.ageNow("person" to a.person, "age" to n(WikiDates.years(born, WikiDates.today(today))), "date" to d(born))
                    else -> WikiStrings.noDeath("person" to a.person)
                }
            }
            else -> return null
        }.render(langs)
        val month = WikiAnswer.month(copy.date, lang)?.let { WikiStrings.from("month" to it).render(langs) }
        return listOfNotNull(line, month).joinToString(" ")
    }

    /** fix-wiki-review-143 (9): the can't-tell for [a] when its article's dates can't be read in time. */
    fun cantTell(a: Ask): String? {
        val (subject, lang) = when (a) { is Ask.Age -> a.person to a.lang; is Ask.Span -> a.subject to a.lang; else -> return null }
        return WikiStrings.noDates("subject" to subject).render(Langs.of(Lang.of(lang)))
    }

    /** The question Robot asks for [a] Which. */
    fun which(a: Ask.Which): String = WikiStrings.which().render(Langs.of(Lang.of(a.lang)))
}
