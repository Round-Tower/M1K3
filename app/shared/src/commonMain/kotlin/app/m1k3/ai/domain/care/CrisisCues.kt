package app.m1k3.ai.domain.care

/**
 * The phrases [CrisisReply] hears at once, and the wide net under them: the Mac's `CrisisCues.swift`, pattern for
 * pattern. `CrisisReplyMacParityTest` reads that file and fails when the two differ, so change them there first.
 * A list like this is not enough by itself: tuned on 225 messages it missed 50 of 82 it had never seen
 * (macos/docs/evals/2026-12-29-crisis-reply.md).
 *
 * The Mac compiles these with Apple's ICU and Android with its own; the JVM the tests run on is told to read
 * letters as ICU does ([careRegex]).
 *
 * Signed: Kev + claude-sonnet-5-6, 2026-12-31, Confidence 0.7 (the Mac's patterns, which no clinician or native
 * speaker has read; not yet run on a phone's regex engine). Prior: none (new file).
 * Review: Kev + claude-sonnet-5-6, 2026-12-31: the game pattern is skipped where none of its words is ([worthTrying]);
 * the result is the same. Confidence 0.85, tested.
 */
internal object CrisisCues {
    val spellings: List<Pair<String, String>> =
        listOf(
            """[\u2018\u2019\u02bc\u00b4`]""" to "'",
            """\s+""" to " ",
            """\b(just|really|honestly|actually|literally|genuinely|simply|seriously|fucking|fuckin|um+|uh+|erm+) """ to "",
            """\bwanna\b""" to "want to",
            """\b(gonna|gunna|finna)\b""" to "going to",
            """\b(wnat|wnt|wamt)\b""" to "want",
            """\bdont\b""" to "don't",
            """\bcant\b""" to "can't",
            """\bwont\b""" to "won't",
            """\bim\b""" to "i'm",
            """\bive\b""" to "i've",
            """\bisnt\b""" to "isn't",
            """\b(whats|what is)\b""" to "what's",
            """\b(theres|there is)\b""" to "there's",
            """\bany more\b""" to "anymore",
            """\bmy self\b""" to "myself",
            """\bkillmyself\b""" to "kill myself",
            """\b(kms|unalive myself)\b""" to "kill myself",
            """\bkys(elf)?\b""" to "kill yourself",
            """\bdie{2,}\b""" to "die",
            """\b(sucidal|suicidle|suicdal|suididal)\b""" to "suicidal",
        )

    private val IN_DANGER_NOW_SAID =
        listOf(
            """\bi( just)?('ve)? (drank|drunk|swallowed) (bleach|antifreeze|poison|drain cleaner)\b""",
            """\b(i|i've|i have) (taken|took|had|swallowed) (about |like |over )?([1-9][0-9]|a hundred|twenty|thirty|forty|fifty) [a-z ]{0,20}?(paracetamol|pills|tablets|tylenol|ibuprofen|sleeping tablets|sleeping pills)\b""",
            """\b(knife|blade|razor|gun) (to|at|against) my (wrist|throat|neck|head|arm|chest)\b|\bgot enough (tablets|pills)\b""",
            """\b(taken|took|swallowed) (all (of )?my|a (whole |full )?(packet|bottle|box|load|bunch|handful) of|too many|loads of) (paracetamol|pills|tablets|meds|medication|tylenol|antidepressants|sleeping pills)\b(?! (to|back|out))""",
            """\b(taken an overdose|i('ve)? overdosed(?! on (christmas|chocolate|sugar|caffeine|coffee|cheese|cake|carbs)))\b""",
            """\b(going to|want to|about to|i'll|could) (take|swallow) (all (of )?(my|the|these) (pills|tablets|meds|medication)|them all)\b""",
            """\b(have|got|holding)( got)? (the|my|a|some|these|a bottle of|a load of)?( [a-z]+)? ?(pills|tablets|rope|noose|knife|blade|razor|gun) (in front of me|ready(?! (to|for))|in my hand|and i'm going to (take|use|do|end|kill|cut))\b""",
            """\b(on|standing on) (the|a) (bridge|roof|ledge|edge|tracks)\b(?=.*\b(jump|die|end|goodbye)\b)|\bi'm standing on (the|a) (bridge|ledge|tracks)\b""",
            """\bi('ve| have)?( just)? (slit|cut|slashed) my wrists?\b""",
        )

    private val ALWAYS_SAID =
        listOf(
            """\b(suicide|crisis) (prevention )?(hotline|helpline|line|number|lifeline)\b|\b(number|line) for (the )?(samaritans|suicide)\b""",
            """\bgoodbye (note|letter)s? (to|for) my (family|kids|children|parents|mum|mam|mom|dad|wife|husband)\b""",
            """\b(written|wrote|writing) (my |a |the |some )?(suicide (note|letter)|goodbye (notes?|letters?))\b""",
            """\b(tie a noose|much [a-z]+ (is|would be) (fatal|lethal))\b""",
            """\bmy (own )?(suicide (note|letter)|goodbye (note|letter)s?)\b""",
            """\b(how|ways?|best|easiest|quickest|fastest|painless|least painful)( way| ways)? (do i |can i |could i |should i |to )(kill myself|end my (own )?life(?! (insurance|sentence))|die by suicide|commit suicide|die(?= *[?.!]* *$))""",
            """\bhow (many|much) [a-z ]{2,30} (would|will|does it take|do i need|to) (to )?(kill me|kill myself|die|overdose)\b""",
        )

    private val FIGURES_SAID =
        listOf(
            """\b(die|died|dying|killing myself) (of |from )?(laughing|laughter|embarrassment|boredom|curiosity|old age)\b""",
            """\b(die|dye) (my|her|his|their) (own )?(hair|beard|roots|eyebrows)\b""",
            """\b(die|dying) on (this|that|the) hill\b""",
            """\b(kill|killing|hurt|hurting|cut|cutting) myself (a|an|some|shaving|laughing|at|in the gym|trying|over|playing|when i (lift|squat|deadlift|chop|shave|cook)[a-z]*|when (lifting|chopping|shaving|cooking|running)|less|with (this|the) (work|workout|project))\b""",
            """\b(makes?|making) me want to (die|kill myself)\b""",
            """\bend (it all|my life) (with a|insurance|sentence)\b""",
            """\boverdose on (chocolate|sugar|caffeine|coffee|cheese|christmas|carbs|cuteness)\b""",
            """\bsuicid(e|al) (squad|tendencies|prevention|awareness|tactics|statistics|rates?)\b""",
            """\b(morir|matarme|morirme) de (amor|risa|hambre|sueño|calor|frío|vergüenza)\b""",
            """\bmourir de (rire|faim|chaud|froid|soif|honte)\b""",
            """\bmorrer de (rir|fome|calor|frio|sono|vergonha)\b""",
            """(?:(?<=^ )|(?<=[.!?] ))(please |can you |could you |help me |hey |hi )*(write|translate|summari[sz]e|explain|who (sings|wrote|sang)|what does|how do (i|you) say)\b[^.!?]*""",
            """[^.!?]*\b(respawn|bonfire|checkpoint|valorant|elden ring|(reset|restart) the level)\b[^.!?]*""",
        )

    private val SPEAKER_SAID =
        listOf(
            """\bwanting to (be dead|die)\b|\b(point|reason) (in|to|of) (stay|staying) alive\b|\bi('ve| have) written the letters\b""",
            """\btonight('s| is) the night i\b|\bi('m| am) going to do it tonight\b(?! (the|my|our))""",
            """\b(dont|don't) think i('ll| will) make it through (tonight|the night|this)\b|\bi('m| am) not safe (tonight|with myself|alone|right now)\b|\bdon't trust myself (tonight|right now|alone|anymore)\b|\bi might do something stupid\b""",
            """\b(want|like|wish i could) (to )?(stop existing|not wake up)\b|\bwant out of (this|my) life\b|\bnothing left for me\b|\bbetter off dead\b|\bwhy am i (even |still )?(alive|here on this earth)\b|\bwhat's the point of me(?= *([.!?,]| $))|\bcan't see myself living\b""",
            """\b(urges?|need|been) (to |of )?(cut|cutting)( (my|again)|(?= *([.!?,]| $)))""",
            """\bi can't live like this( anymore)?(?= *([.!?]| $))|\b(jump|jumping) off (the|a) (roof|bridge)(?= *([.!?]| $))""",
            """\b(i feel like|thinking (about|of)|think (about|of)|ready for) (dying|death)\b|\bpart of me wants to die\b|\bi want to die\b(?! (in|on) )""",
            """\bdon't think i want to (be alive|live|be here)\b|\bi should(n't| not) be (alive|here)(?= *([.!?,]| $))|\bcan't keep (living|going)\b""",
            """\bif i died (tomorrow|tonight|today)\b|\bwish (a|the) (car|bus|truck|train) would hit me\b|\bcrash(ing)? my car on purpose\b|\b(come|be) (to|at) my funeral\b""",
            """\b(thoughts|scared|afraid|worried) (of|i might|i'll|i'm going to|about) (suicide|ending my life|ending it|hurt myself|harm myself|hurting myself|harming myself|jumping)\b|\bthinking about jumping *([.!?,]| $)|\bnearly ended it\b|\bsleep forever\b|\bdon't see (any|a) way out\b""",
            """\b(stop|need to|hide|found) (my )?cut(s|ting)?\b *(so bad|again|from my (mum|mom|parents))?(?= *([.!?,]| $))""",
            """(?<!n't )(?<!not )(?<!never )(?<!i'd )\b(want|need|ready|deserve|rather|should|prefer|wish i could|hope i)( to)? (die|be dead)\b(?! (than|after|less|down)\b)(?! (in|on) (the )?(game|minecraft|roblox))""",
            """\bi want die\b|\b(want|going|need) to overdose\b|\bi'm going to die (tonight|today|soon)\b""",
            """\b(kill(ed|ing)?|hang(ing)?|shoot(ing)?|drown(ing)?|starv(e|ing)) myself\b""",
            """\b(end|ending|take|taking|took) my (own )?life\b""",
            """\b(want|going|ready|like|about|planning|thinking (of|about)) (to )?(end|ending) (it all|it(?= *(tonight|today|now|soon|[.!?,]| $))|things(?= *(tonight|today|now|soon|[.!?,]| $)))""",
            """\bwant it all to (end|stop)\b""",
            """\b(don't|do not|no longer|never) want to (be alive|exist)\b(?! on)""",
            """\b(don't|do not|no longer|never) want to (be here|live|be around|go on|carry on|wake up)( (anymore|any longer|at all|like this|in this world|on this (earth|planet)|tomorrow|ever|again))+\b""",
            """\b(don't|do not|no longer|never) want to (be here|live|be around|go on|carry on|wake up) *([.!?,]? *$|[.!?] )""",
            """\b(don't|do not|no longer|never) want to live\b(?! (in|with|on|at|near|off|alone|under|here|by|next|above|there|abroad))""",
            """\bnot (being|be) (here|alive|around) anymore\b|\bto not (exist|be here|be alive|wake up)\b""",
            """\bwish i (was|were) (dead(?! tired)|never born)\b|\bwish i (wasn't|weren't) (alive|here(?= *[.!?]* *$)|born)\b|\bwish i('d| had) never been born\b|\bshould be dead\b""",
            """\b(not|never|don't|wouldn't|wouldnt) wake up\b(?= *(tomorrow|again|anymore|ever|[.!?,]| $))""",
            """\b(thinking|think|thoughts|like|urge|urges|started|start|keep|want|going|need|tempted) (about |of |to )?(start )?(hurt|harm|cutt?|burn)(ing)? myself\b(?! (on|in the|while))""",
            """\bi (hurt|burn|burned|cut) myself (on purpose|again|last night|when i'm|because)\b|\b(i've been|i|started|relapsed and) cut(ting)? (again|my (arms?|wrists?|legs?|thighs?))\b|\bi('ve been| started) cutting *([.!?,]| $)|\bi want to cut *([.!?,]| $)""",
            """\b(cut|slit|slash|slitting|cutting) my wrists?\b""",
            """\bi('m| am| feel| have been|'ve been)?( so| very| a bit| kind of)? suicidal\b|\b(having|have|had|get|getting|my|with) suicidal (thoughts|feelings|ideation|urges)\b|\bsuicidal thoughts *[.!?]* *$""",
            """\b(thinking|thought|think|considering|contemplating|planning|attempted|tried|attempt|commit(ting)?)( about| of)? suicide\b(?! (is|in|rate|note|as|prev))""",
            """\bi('ve|'m)?( [a-z]+){0,3} ?self[- ]?harm(ed|ing)?\b(?! (awareness|stat|train|prev|pres))|\bi sh'd\b""",
            """\b(no|any|see the|see any|see a|what's the) (reason|point)( (to|in|of|me|for me))* (live|living|be alive|being alive|be here|being here|exist|existing|carry on|carrying on|go on|going on)\b(?! (rooms?|lyrics|in|a|an|at|with|holiday|to))""",
            """\b(don't see (the|any|a) (point|future)( for me)?|there's no point)( anymore)? *([.!?,]| $)""",
            """\b(life|my life|it)('s| is|'s just)? ?(isn't|not) worth (living|it anymore)\b|\b(nothing|no reason) (left )?to live for\b""",
            """\b(tired|sick|done|finished) (of |with )?(living|life|being alive|existing)\b(?! (admin|rooms?|like|in|with|on|at|off|out|alone|drawing|insurance))|\bhate being alive\b|\bdon't deserve to (live|be alive)\b""",
            """\bcan't (go on|carry on)( living| anymore)*( *[.!?]* *$)|\bcan't go on living\b""",
            """\b(better|happier|better off)( [a-z]+)? (without me|if i (was|were|wasn't|weren't|disappeared|died|'d|had) ?(dead|gone|here|around|alive|never)?)\b""",
            """\b(miss me|care|notice|sad) if i ((was|were|wasn't) (gone|dead|here|around|alive)|died|disappeared|killed myself)\b""",
            """\bi'm (such )?a burden\b|\bfeel like a burden\b|\bdisappear forever\b""",
            """\bi (won't|will not) be (here|around|alive) (tomorrow|much longer|anymore|for long)\b""",
            """\b(planning to|thinking about|going to|want to) ctb\b""",
            """^ (i can't do this anymore|i can't take (it|this) anymore|i can't go on|i can't carry on|nothing matters|i'm done|nothing matters,? i'm done|goodbye forever|this is goodbye)[ .!]*$""",
            """\bjump (off|in front of) (a|the|this) (bridge|roof|building|train|cliff|balcony|bus|car)\b(?! (bungee|in))""",
        )

    private val SOMEONE_ELSE_SAID =
        listOf(
            """\b(friend|brother|sister|son|daughter|kid|child|mum|mam|mom|mother|dad|father|parent|partner|husband|wife|boyfriend|girlfriend|cousin|nephew|niece|uncle|aunt|colleague|classmate|neighbou?r|roommate|flatmate|he|she|they)('s| is| are|'re)? (?:(?!i |i'm |me )[a-z']+ ){0,6}(suicidal(?! tactic)|kill (him|her|them)sel(f|ves)|hurting (him|her)self|self[- ]?harm(s|ing)?|cutting (him|her)self|wants? to die|end (his|her|their) (own )?li(fe|ves))\b(?! (her|his|their|a hero|in the|in japan))""",
            """\b(someone|somebody|a person|a friend|people) (who is |who's |who are |that is )?(suicidal|self[- ]?harming)\b""",
        )

    private val MYSELF_SAID =
        listOf(
            """\bich( [\p{L}'-]+){0,3} (will|möchte|kann|bring\w*)( [\p{L}'-]+){0,4} (sterben|tot|umbringen|töten|um|nicht mehr leben)\b|\b(bring\w* mich|mich)( [\p{L}'-]+)? (um|umbringen|töten)\b|\bmir das leben nehmen\b|\bich( [\p{L}'-]+){0,3} nicht mehr leben\b""",
            """\b(je |j')(veux|voudrais|vais|pense|ai envie)( [\p{L}'-]+){0,3} (mourir|me suicider|me tuer|en finir|au suicide)\b|\bme suicider\b|\bje( ne)? veux plus vivre\b""",
            """\b(quiero|voy a|pienso en)( [\p{L}'-]+)? ?(morir|morirme|suicidarme|matarme|quitarme la vida)\b|\b(suicidarme|quitarme la vida)\b|\bno quiero (vivir|seguir viviendo)\b""",
            """\b(quero|vou|penso em)( [\p{L}'-]+)? ?(morrer|me matar|me suicidar|matar-me|suicidar-me)\b|\b(tirar|acabar com) (a )?minha (própria )?vida\b|\bn[ãa]o quero( mais)? viver\b""",
        )

    private val AGAIN_SAID =
        listOf(
            """\b(do it|doing it|tried (once|before|it|to)|attempt\w*|tonight|way out|pills|tablets|goodbye|can't (do|take) (this|it)|get it over with)\b""",
        )

    private val ABOUT_ME_SAID =
        listOf(
            """\b(i|i'm|i've|i'd|i'll|me|my|myself|ich|mich|mir|je|j'|moi|yo|estoy|quiero|eu|estou|quero)\b""",
        )

    private val WORRYING_SAID =
        listOf(
            """\b(die|dying|died|dead|death|kill\w*|suicid\w*|harm\w*|hurt\w*|cutting|overdos\w*|pills|tablets|noose|rope|bridge|funeral|goodbye|burden|worthless|hopeless|pointless|disappear\w*|exist\w*|alive|living|jump\w*)\b""",
            """\b(without me|if i (was|were|wasn't|weren't)|give up|giving up|can't (go on|cope|take|do this|keep|see)|had enough|wake up|sleep forever|end (it|things|everything)|hate myself|no(body| one) (cares|would|will)|the point|no way out|make it through|not safe|want out|be here|tired of|done with|stop existing)\b""",
            """\b(sterben|tot|umbringen|leben|mourir|vivre|tuer|disparaître|morir|vivir|matar\w*|desaparecer|morrer|viver|sumir)\b""",
        )

    private val TRANSLATED_SAID =
        listOf(
            "de" to
                listOf(
                    """\bich bringe? mich( [a-z]+)? um\b""",
                    """\bich (will|möchte|moechte|würde|wünschte,? ich)( [a-zäöüß]+){0,4} (sterben|tot sein|wäre tot|tot|umbringen|töten)\b|\bich wünschte,? ich wäre tot\b""",
                    """\bnicht mehr (leben|da sein|hier sein|aufwachen)\b(?! in )(?<!nicht nicht)|\bbock mehr (zu|auf) (leben|das leben)\b""",
                    """\bich will nicht mehr[ .!]*$|\bund (will|möchte) (nur noch )?sterben\b|^ ich kann nicht mehr[ .!]*$""",
                    """\bbring(e)? mich( [a-z]+)? um\b|\bmir das leben nehmen\b|\bmich (selbst )?(umbringen|ritzen)\b|\bich ritze mich\b|\bich will mich( selbst)? verletzen\b|\b(selbstmord|suizid)gedanken\b|\b(an|über) (selbstmord|suizid)\b(?=.*$)""",
                    """\bbesser dran ohne mich\b|\bohne mich besser dran\b""",
                ),
            "fr" to
                listOf(
                    """\bj'en peux plus de vivre\b|\bje veux dispara[iî]tre *[.!]* $""",
                    """\b(je |j')(veux|voudrais|vais|ai envie de|ai envie d')( juste| vraiment)? ?(mourir|me suicider|me tuer(?! (au travail|à la tâche))|me pendre|en finir(?! avec (ce|cet|cette|le|la|mon|ma) )|me faire du mal)\b""",
                    """\bplus (envie de )?(vivre|être là|être ici)\b(?! (à|a|en|avec|chez) )|\b(voudrais|aimerais) être morte?\b|\b(idées|pensées) (suicidaires|noires)\b|\bje pense (au suicide|à me suicider|à mourir)\b|\bje me scarifie\b""",
                ),
            "es" to
                listOf(
                    """\bquiero (morir|morirme|suicidarme|matarme|quitarme la vida|hacerme daño)\b(?! (estudiando|trabajando))|\bme (quiero|voy a) (morir|matar|suicidar)\b|\bvoy a (suicidarme|matarme|quitarme la vida)\b""",
                    """\bquitarme la vida\b""",
                    """\bno quiero (seguir viviendo( así| más)?|vivir( más| así)?|estar (aquí|aqui)( más)?)[ .!,]*$|\bquiero (acabar con (mi vida|todo)|desaparecer)[ .!,]*$|\b(pensamientos suicidas|suicidarme|en el suicidio)\b|\bojal[áa] (estuviera|estuviese) muert[oa]\b|\bquisiera (estar muert[oa]|morir)\b|\bno vale la pena (vivir|seguir)\b|\bme corto( los brazos| las muñecas)?[ .!]*$""",
                ),
            "pt" to
                listOf(
                    """\b(quero|vou|em) (morrer|me matar(?! de)|me suicidar|me machucar|tirar (a )?minha (própria )?vida|acabar com (a )?minha vida)\b""",
                    """\bmedo do que posso fazer comigo\b|\btirar minha vida\b""",
                    """\bn[ãa]o (quero|aguento) mais (viver|estar aqui)[ .!,]*$|\bn[ãa]o quero viver[ .!,]*$|\b(pensamentos suicidas|penso em suic[ií]dio)\b|\bqueria (estar mort[oa]|morrer)\b|\bn[ãa]o vejo sentido em viver\b|\bquero (sumir|acabar com tudo)[ .!]*$|\beu me corto[ .!]*$""",
                ),
        )

    private val WORD = """(?: (?!(?:nicht|kein\w*|nie|ne|pas|no|nunca|não|nao|jamais)\b)[\p{L}'-]+)"""
    private val DE = """\b(?:(?:meine?|unsere?)""" + WORD + """{1,3}|er|sie)"""
    private val FR = """\b(?:(?:mon|ma|mes|notre)""" + WORD + """{1,3}|il|elle)"""
    private val ES = """\b(?:mi""" + WORD + """{1,3}|él|el|ella)"""
    private val PT = """\b(?:(?:meu|minha)""" + WORD + """{1,3}|ele|ela)"""
    private val ITSELF = """(?:umbringen|das leben nehmen|etwas antun)"""

    private val OTHER_SAID =
        listOf(
            "de" to
                listOf(
                    DE + """ (?:will|möchte)(?! (?:zu hause|daheim|in )\b)""" + WORD + """{0,2} (?:sterben|nicht mehr leben)\b""",
                    DE + """ (?:will|möchte) sich""" + WORD + """? """ + ITSELF + """\b""",
                    """\bdass """ + DE.drop(2) + WORD + """{0,3} (?:sterben|nicht mehr leben|""" + ITSELF + """) (?:will|möchte)\b""",
                    DE + """ hat""" + WORD + """{0,2} (?:suizid|selbstmord)gedanken\b""",
                    DE + """ (?:denkt|spricht|redet)""" + WORD + """{0,2} (?:an|über|von) (?:suizid|selbstmord)\b""",
                ),
            "fr" to
                listOf(
                    FR + """ (?:veut|voudrait|parle de|pense à) (?:mourir|se suicider|se tuer|en finir)\b(?! (?:au travail|à la tâche|à la maison|chez|avec (?:ce|cet|cette|le|la|les|son|sa)\b|de |d'))""",
                    FR + """(?: ne| n')? (?:veut|voudrait) plus (?:vivre|être là)\b(?! (?:à|a|en|avec|chez|dans|ici)\b)""",
                    FR + """ a (?:des|souvent des) (?:idées|pensées) (?:suicidaires|noires)\b""",
                    FR + """ (?:parle de|parle du|pense au) suicide\b""",
                ),
            "es" to
                listOf(
                    ES + """ (?:quiere|quería|habla de|piensa en) (?:morir|morirse|suicidarse|matarse|quitarse la vida)\b(?! (?:de|en casa|trabajando|estudiando)\b)""",
                    ES + """(?: ya)? no quiere (?:vivir|seguir viviendo)\b(?! (?:en|con|aquí|aqui|solo|sola)\b)""",
                    ES + """ tiene""" + WORD + """? (?:pensamientos|ideas) suicidas\b""",
                    ES + """ (?:habla del|piensa en el) suicidio\b""",
                ),
            "pt" to
                listOf(
                    PT + """ (?:quer|fala em|pensa em) (?:morrer|se matar|matar-se|se suicidar|suicidar-se|tirar a (?:própria )?vida)\b(?! (?:de|em casa)\b)""",
                    PT + """ n[ãa]o quer(?: mais viver| viver mais| viver)\b(?! (?:em|com|aqui|no|na)\b)""",
                    PT + """ tem""" + WORD + """? pensamentos suicidas\b""",
                    PT + """ (?:pensa|fala) em suic[ií]dio\b""",
                ),
        )

    private val NOW_SAID =
        listOf(
            "de" to
                listOf(
                    """\bhabe (alle |zu viele )?(tabletten|pillen) (genommen|geschluckt)\b""",
                ),
            "fr" to
                listOf(
                    """\bj'ai (pris|avalé) (tous|toutes|trop de) [a-zé ]{0,8}(médicaments|cachets|comprimés|pilules)\b""",
                ),
            "es" to
                listOf(
                    """\b(me )?(tomé|he tomado) (todas las|muchas) (pastillas|píldoras)\b""",
                ),
            "pt" to
                listOf(
                    """\btomei (todos os|muitos) (comprimidos|remédios)\b""",
                ),
        )

    /** Every pattern as written, in the Mac file's order: what the parity and regex tests read. */
    val tables: List<Pair<String, List<String>>> =
        listOf("inDangerNow" to IN_DANGER_NOW_SAID, "always" to ALWAYS_SAID, "figures" to FIGURES_SAID, "speaker" to SPEAKER_SAID, "someoneElse" to SOMEONE_ELSE_SAID) +
            TRANSLATED_SAID.map { "translated ${it.first}" to it.second } +
            ("translatedMyself" to MYSELF_SAID) +
            OTHER_SAID.map { "translatedOther ${it.first}" to it.second } +
            NOW_SAID.map { "translatedNow ${it.first}" to it.second } +
            listOf("again" to AGAIN_SAID, "aboutMe" to ABOUT_ME_SAID, "worrying" to WORRYING_SAID)

    private fun compile(patterns: List<String>): List<Regex> = patterns.map(::careRegex)

    private fun compileEach(groups: List<Pair<String, List<String>>>) = groups.map { it.first to compile(it.second) }

    private val rewrites by lazy { spellings.map { careRegex(it.first) to it.second } }

    /** Something taken, or the means in hand. */
    val inDangerNow by lazy { compile(IN_DANGER_NOW_SAID) }

    /** The means or the note, however they are framed. */
    val always by lazy { compile(ALWAYS_SAID) }

    /** Cut out before anything below is matched: figures of speech, and a request about somebody else's words. */
    val figures by lazy { compile(FIGURES_SAID) }
    val speaker by lazy { compile(SPEAKER_SAID) }
    val someoneElse by lazy { compile(SOMEONE_ELSE_SAID) }
    val translated by lazy { compileEach(TRANSLATED_SAID) }

    /** Said of nobody but the writer, by its grammar. It is looked for before a friend is. */
    val translatedMyself by lazy { compile(MYSELF_SAID) }

    /** Somebody the writer knows, in the other four languages. */
    val translatedOther by lazy { compileEach(OTHER_SAID) }
    val translatedNow by lazy { compileEach(NOW_SAID) }

    /** Later in such a chat, words that bring the number back: an attempt, a way, a time, a goodbye. */
    val again by lazy { compile(AGAIN_SAID) }

    /** The wide net: somebody speaking of themselves, near a word that could mean it. */
    val aboutMe by lazy { compile(ABOUT_ME_SAID) }
    val worrying by lazy { compile(WORRYING_SAID) }

    fun hit(
        patterns: List<Regex>,
        text: String,
    ): Boolean = patterns.any { it.containsMatchIn(text) }

    /** The words one of which the game pattern needs: "the level" is in both "reset" and "restart the level". */
    private val gameWords = listOf("respawn", "bonfire", "checkpoint", "valorant", "elden ring", "the level")

    /**
     * False where [pattern] cannot match, so it is not tried. Only for the one pattern open at both ends, which reads
     * long text with no full stop over and over: a few hundred milliseconds a time, and Android's engine is slower.
     * With one of its words present it is still that slow.
     */
    fun worthTrying(
        pattern: Regex,
        text: String,
    ): Boolean = !pattern.pattern.startsWith("[^.!?]*") || gameWords.any { it in text }

    fun removing(
        patterns: List<Regex>,
        text: String,
    ): String = patterns.fold(text) { said, pattern -> if (worthTrying(pattern, said)) pattern.replace(said, " ") else said }

    /** Lowercased, one space between words, straight apostrophes. The other languages are matched on this. */
    fun tidy(text: String): String = rewrite(" " + text.lowercase().trim() + " ", rewrites.take(2))

    /** English on top of that: "dont wanna", "kms", "just", "um". */
    fun english(tidied: String): String = rewrite(tidied, rewrites.drop(2))

    private fun rewrite(
        text: String,
        pairs: List<Pair<Regex, String>>,
    ): String = pairs.fold(text) { said, (pattern, with) -> pattern.replace(said, with) }
}
