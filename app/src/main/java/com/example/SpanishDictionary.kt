package com.example

import java.text.Normalizer

/**
 * Diccionario de la Lengua Española (DLE / RAE) integrado localmente en AETHER.
 * Proporciona lemas, etimologías, categorías gramaticales, acepciones precisas,
 * sinónimos, antónimos, ejemplos y compendio ortográfico/gramatical completo de la RAE.
 */
object SpanishDictionary {

    data class DictionaryEntry(
        val word: String,
        val etymology: String,
        val category: String,
        val meanings: List<String>,
        val synonyms: List<String> = emptyList(),
        val antonyms: List<String> = emptyList(),
        val example: String = ""
    ) {
        fun toFormattedString(): String {
            val sb = StringBuilder()
            sb.append("📖 DICCIONARIO DE LA LENGUA ESPAÑOLA (DLE / RAE)\n")
            sb.append("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━\n")
            sb.append("LEMA: ${word.uppercase()}\n")
            if (etymology.isNotBlank()) {
                sb.append("Etimología: $etymology\n")
            }
            sb.append("Categoría: $category\n\n")
            meanings.forEachIndexed { index, meaning ->
                sb.append("${index + 1}. $meaning\n")
            }
            if (synonyms.isNotEmpty()) {
                sb.append("\nSinónimos: ${synonyms.joinToString(", ")}\n")
            }
            if (antonyms.isNotEmpty()) {
                sb.append("Antónimos: ${antonyms.joinToString(", ")}\n")
            }
            if (example.isNotBlank()) {
                sb.append("Ejemplo: «$example»\n")
            }
            sb.append("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━\n")
            sb.append("Fuente: Base Léxica RAE / ASALE — Modo Local AETHER")
            return sb.toString()
        }
    }

    private val entries = mutableMapOf<String, DictionaryEntry>()
    private val normalizedIndex = mutableMapOf<String, String>()

    // Compendio Gramatical y Ortográfico RAE
    val grammarGuides = mapOf(
        "acentuacion" to """
            REGLAS FUNDAMENTALES DE ACENTUACIÓN (RAE):
            • Agudas: Llevan tilde en la última sílaba si terminan en vocal, -n o -s (ej. 'reloj', 'compás', 'sofá', 'balón').
            • Llanas o graves: Llevan tilde en la penúltima sílaba si NO terminan en vocal, -n o -s (ej. 'árbol', 'césped', 'examen' [sin tilde], 'cárcel').
            • Esdrújulas: Llevan tilde siempre en la antepenúltima sílaba (ej. 'música', 'cántaro', 'brújula').
            • Sobresdrújulas: Llevan tilde siempre antes de la antepenúltima sílaba (ej. 'comunícaselo', 'fácilmente').
            • Diptongos y Hiatos: Hay hiato con tilde en vocal cerrada tónica unida a abierta átona (ej. 'raíz', 'tía', 'baúl', 'día').
            • Tilde diacrítica: Distingue pares con distinta función (él/el, tú/tu, mí/mi, té/te, más/mas, dé/de, sé/se, sí/si, aún/aun).
        """.trimIndent(),
        "puntuacion" to """
            SIGNOS DE PUNTUACIÓN DE LA LENGUA ESPAÑOLA (RAE):
            • Punto (.): Cierra oraciones y enunciados con sentido completo (seguido, aparte, final).
            • Coma (,): Delimita incisos, enumeraciones, vocativos y orden sintáctico alterado. Nunca separa sujeto de verbo.
            • Punto y coma (;): Separa proposiciones yuxtapuestas extensas o miembros de enumeraciones complejas con comas internas.
            • Dos puntos (:): Introducen citas textuales, enumeraciones anunciadas, conclusiones explicativas o cartas/correos.
            • Signos dobles (¿? / ¡!): En español son obligatorios al inicio y al final de la oración exclamativa o interrogativa.
            • Raya (—) y Comillas (« » / " "): Diálogos, aclaraciones parentéticas y citas de discurso directo.
        """.trimIndent(),
        "figuras_retoricas" to """
            FIGURAS RETÓRICAS Y RECURSOS ESTILÍSTICOS (DLE):
            • Metáfora: Traslación del sentido recto de una voz a otro figurado, en virtud de una comparación tácita.
            • Metonimia: Designación de algo con el nombre de otra cosa tomando el efecto por la causa, el continente por el contenido o el autor por la obra.
            • Oxímoron: Unión sintáctica de dos términos que se contradicen (ej. 'silencio atronador', 'fuego helado').
            • Hipérbole: Exageración deliberada que aumenta o disminuye de forma extraordinaria lo que se dice.
            • Paradoja: Expresión de un enunciado en apariencia contradictorio que encierra una verdad profunda.
            • Sinestesia: Atribución de una sensación propia de un sentido corporal a otro diferente (ej. 'dulce melodía', 'voz áspera').
        """.trimIndent(),
        "locuciones_latinas" to """
            LOCUCIONES LATINAS EN EL DICCIONARIO ESPAÑOL:
            • A priori: Antes de examinar el asunto o con anterioridad a la experiencia empírica.
            • A posteriori: En base a la experiencia o después de haber sucedido un hecho.
            • Ad hoc: Adecuado, dispuesto especialmente para un fin determinado.
            • In situ: En el mismo sitio o lugar original donde se produce el fenómeno.
            • Mutatis mutandis: Cambiando lo que se deba cambiar; con las adaptaciones pertinentes.
            • Grosso modo: A grandes rasgos, de manera aproximada (sin preposición 'a').
            • Sui generis: De su propio género o especie, muy peculiar o inclasificable.
            • Quid pro quo: Una cosa por otra; sustitución o intercambio de elementos.
            • Carpe diem: Aprovecha el día presente y el momento efímero.
        """.trimIndent()
    )

    init {
        registerBaseDictionary()
    }

    private fun add(
        word: String,
        etymology: String,
        category: String,
        meanings: List<String>,
        synonyms: List<String> = emptyList(),
        antonyms: List<String> = emptyList(),
        example: String = ""
    ) {
        val entry = DictionaryEntry(word, etymology, category, meanings, synonyms, antonyms, example)
        entries[word.lowercase()] = entry
        normalizedIndex[normalize(word)] = word.lowercase()
    }

    private fun normalize(str: String): String {
        val normalized = Normalizer.normalize(str.lowercase(), Normalizer.Form.NFD)
        return Regex("\\p{InCombiningDiacriticalMarks}+").replace(normalized, "").trim()
    }

    fun lookup(query: String): DictionaryEntry? {
        val clean = query.trim().lowercase()
        // 1. Direct match
        entries[clean]?.let { return it }

        // 2. Normalized match (without accents)
        val norm = normalize(clean)
        normalizedIndex[norm]?.let { key ->
            entries[key]?.let { return it }
        }

        // 3. Substring or prefix match
        val foundKey = entries.keys.firstOrNull { it.equals(clean, ignoreCase = true) || normalize(it) == norm }
        if (foundKey != null) return entries[foundKey]

        return null
    }

    fun search(query: String, limit: Int = 12): List<DictionaryEntry> {
        val clean = query.trim().lowercase()
        val norm = normalize(clean)
        if (clean.isBlank()) return entries.values.take(limit).toList()

        return entries.values.filter {
            it.word.contains(clean, ignoreCase = true) ||
            normalize(it.word).contains(norm) ||
            it.meanings.any { m -> m.contains(clean, ignoreCase = true) || normalize(m).contains(norm) } ||
            it.synonyms.any { s -> s.contains(clean, ignoreCase = true) }
        }.take(limit)
    }

    fun getWordCount(): Int = entries.size

    fun getAllWordsPreview(limit: Int = 20): List<String> {
        return entries.keys.sorted().take(limit)
    }

    fun getRandomWord(): DictionaryEntry? {
        return if (entries.isNotEmpty()) entries.values.random() else null
    }

    private fun registerBaseDictionary() {
        // A
        add(
            "abstracción",
            "Del lat. abstractio, -ōnis.",
            "f. Sustantivo femenino",
            listOf(
                "Acción y efecto de abstraer o abstraerse.",
                "Operación mental destinada a aislar conceptualmente una propiedad o función de un objeto prescindiendo de otras.",
                "Idea, noción o concepto aislado de la realidad concreta."
            ),
            listOf("conceptualización", "generalización", "aislamiento mental"),
            listOf("concreción", "materialidad"),
            "La matemática pura es el reino de la más alta abstracción formal."
        )

        add(
            "ataraxia",
            "Del gr. ἀταραξία (ataraxía), de ἀ- (a- 'sin') y ταραχή (tarachḗ 'turbación').",
            "f. Sustantivo femenino",
            listOf(
                "En la filosofía helenística (estoicismo y epicureísmo), serenidad o tranquilidad imperturbable del ánimo ante la adversidad.",
                "Estado de ausencia total de zozobra y equilibrio mental constante."
            ),
            listOf("serenidad", "imperturbabilidad", "sosiego", "ecuanimidad"),
            listOf("inquietud", "zozobra", "desasosiego", "ansiedad"),
            "El sabio estoico perseguía la ataraxia para liberarse de las pasiones caóticas."
        )

        add(
            "algoritmo",
            "Del árabe hispánico *alḥawārizmī, y este del nombre del sabio persa Al-Jwarizmi (s. IX).",
            "m. Sustantivo masculino",
            listOf(
                "Conjunto ordenado y finito de operaciones que permite hallar la solución de un problema.",
                "Secuencia formal de instrucciones lógicas computables destinadas a procesar datos y tomar decisiones."
            ),
            listOf("procedimiento", "método", "fórmula", "secuencia lógica"),
            listOf("arbitrariedad", "improvisación"),
            "Los algoritmos de inferencia local optimizan el consumo de tensores en el dispositivo."
        )

        add(
            "axioma",
            "Del lat. axioma, y este del gr. ἀξίωμα (axíōma 'dignidad', 'proposición evidente').",
            "m. Sustantivo masculino",
            listOf(
                "Proposición tan clara y evidente que se admite sin necesidad de demostración.",
                "En lógica y matemáticas, principio o proposición fundamental que no se deduce de otras dentro del sistema."
            ),
            listOf("postulado", "principio", "premisa evidente", "dogma"),
            listOf("teorema", "conjetura", "hipótesis"),
            "Euclides formuló los axiomas elementales sobre los cuales descansó la geometría durante milenios."
        )

        add(
            "afable",
            "Del lat. affabĭlis, derivado de affāri 'hablar a alguien'.",
            "adj. Adjetivo",
            listOf(
                "Agradable, dulce y suave en la conversación y el trato.",
                "Dicho de una persona: Que acoge con cortesía y benevolencia."
            ),
            listOf("amable", "cordial", "atento", "cortés", "cálido"),
            listOf("arisco", "brusco", "hosco", "áspero"),
            "A pesar de su formidable erudición, mantenía un trato afable y cercano con todos."
        )

        add(
            "aliteración",
            "Del lat. ad 'hacia' y littĕra 'letra'.",
            "f. Sustantivo femenino (Retórica)",
            listOf(
                "Figura retórica que consiste en la repetición notoria de uno o varios sonidos consonánticos dentro de una misma frase o verso para producir un efecto sonoro expresivo."
            ),
            listOf("reiteración fonética", "armonía imitativa"),
            example = "El verso 'En el silencio solo se escuchaba un susurro de abejas que sonaba' es una célebre aliteración de Garcilaso."
        )

        add(
            "altruismo",
            "Del fr. altruisme, acuñado por Auguste Comte a partir del lat. alter 'otro'.",
            "m. Sustantivo masculino",
            listOf(
                "Diligencia en procurar el bien ajeno aun a costa del propio.",
                "Comportamiento moral orientado a auxiliar a otros seres sin esperar contraprestación personal."
            ),
            listOf("filantropía", "generosidad", "desinterés", "benevolencia"),
            listOf("egoísmo", "egolatría", "avaricia"),
            "El altruismo desinteresado es uno de los pilares de la cooperación humana civilizada."
        )

        add(
            "ambivalencia",
            "Del lat. ambi- 'por ambos lados' y valentia 'fuerza, vigor'.",
            "f. Sustantivo femenino",
            listOf(
                "Estado de ánimo en que conviven dos sentimientos, deseos o actitudes opuestos respecto a un mismo objeto o situación.",
                "Propiedad de aquello que puede interpretarse o vivirse en dos sentidos contradictorios."
            ),
            listOf("dualidad", "antagonismo interno", "vacilación", "contradicción"),
            listOf("certeza", "unanimidad", "claridad"),
            "Sentía una profunda ambivalencia entre la tranquilidad de su aldea y la ambición de emigrar."
        )

        add(
            "anacronismo",
            "Del gr. ἀναχρονισμός (anachronismós), de ἀνά (aná 'hacia atrás') y χρόνος (chrónos 'tiempo').",
            "m. Sustantivo masculino",
            listOf(
                "Error que consiste en suponer acaecido un hecho antes o después del tiempo en que realmente sucedió.",
                "Incongruencia que resulta de presentar algo como propio de una época a la que no corresponde."
            ),
            listOf("desfase temporal", "extemporaneidad", "incongruencia cronológica"),
            example = "Pintar a los emperadores romanos llevando reloj de pulsera es un flagrante anacronismo."
        )

        add(
            "antinomia",
            "Del lat. antinomia, y este del gr. ἀντινομία (antinomía), de ἀντί 'contra' y νόμος 'ley'.",
            "f. Sustantivo femenino (Filosofía)",
            listOf(
                "Contradicción real o aparente entre dos leyes, principios o proposiciones demostradas con rigor.",
                "En Kant, conflicto entre las conclusiones de la razón pura cuando traspasa los límites de la experiencia posible."
            ),
            listOf("paradoja", "contradicción", "incompatibilidad lógica"),
            listOf("coherencia", "concordancia"),
            "La antinomia entre libre albedrío y determinismo físico ha ocupado a los pensadores de todas las épocas."
        )

        add(
            "apología",
            "Del lat. tardío apologĭa, y este del gr. ἀπολογία (apología 'discurso de defensa').",
            "f. Sustantivo femenino",
            listOf(
                "Discurso de palabra o por escrito en defensa o alabanza de alguien o algo.",
                "Argumentación razonada que reivindica una doctrina o postura controvertida."
            ),
            listOf("defensa", "justificación", "panegírico", "elogio"),
            listOf("ataque", "censura", "diatriba", "vituperio"),
            "La Apología de Sócrates de Platón recoge el discurso defensivo del filósofo ante el tribunal ateniense."
        )

        add(
            "arquetipo",
            "Del lat. archetypum, y este del gr. ἀρχέτυπον (archétypon 'modelo original').",
            "m. Sustantivo masculino",
            listOf(
                "Modelo o patrón primordial de algo que sirve de norma o ejemplar original.",
                "En la psicología analítica de Carl Jung, imagen o representación simbólica innata y compartida en el inconsciente colectivo de la humanidad."
            ),
            listOf("modelo", "prototipo", "canon", "paradigma original"),
            listOf("copia", "derivado", "imitación"),
            "El héroe mítico que desciende a los infiernos es un arquetipo universal de transformación interior."
        )

        add(
            "asertividad",
            "Derivado de asertivo, y este del lat. assertus 'afirmado'.",
            "f. Sustantivo femenino (Psicología)",
            listOf(
                "Habilidad de expresar los propios derechos, opiniones y emociones de forma clara, directa y respetuosa, sin agredir ni someterse pasivamente."
            ),
            listOf("firmeza", "seguridad", "claridad comunicativa", "apaplomo"),
            listOf("pasividad", "agresividad", "sumisión"),
            "La asertividad le permitió rechazar la propuesta abusiva con serenidad impecable."
        )

        // B
        add(
            "baladí",
            "Del árabe hispánico *baladī 'de la tierra, vulgar, común'.",
            "adj. Adjetivo",
            listOf(
                "De poca importancia, sustancia o valor.",
                "Fútil, trivial, insignificante."
            ),
            listOf("trivial", "fútil", "insignificante", "nimio", "vano"),
            listOf("trascendental", "crucial", "fundamental", "importante"),
            "No malgastes tu atención en cuestiones baladíes cuando hay decisiones críticas en juego."
        )

        add(
            "bello",
            "Del lat. bellus 'bonito, hermoso'.",
            "adj. Adjetivo",
            listOf(
                "Que, por la perfección de sus formas o armonía intrínseca, complace a la vista o al oído y deleita el ánimo.",
                "Excelente, bueno o sublime en su género moral o artístico."
            ),
            listOf("hermoso", "precioso", "sublime", "grácil", "armónico"),
            listOf("feo", "deforme", "desagradable", "grotesco"),
            "El teorema presentaba una demostración tan exacta y simétrica que los geómetras la consideraron bella."
        )

        add(
            "beneplácito",
            "Del lat. beneplācĭtum, compuesto de bene 'bien' y placitum 'lo que place'.",
            "m. Sustantivo masculino",
            listOf(
                "Aprobación, consentimiento o permiso explícito otorgado por una autoridad o persona respetada."
            ),
            listOf("consentimiento", "aprobación", "anuencia", "venia", "permiso"),
            listOf("desaprobación", "veto", "rechazo", "censura"),
            "El proyecto de investigación contó con el beneplácito unánime del comité científico."
        )

        add(
            "benevolencia",
            "Del lat. benevolentia, de bene 'bien' y volens 'que quiere'.",
            "f. Sustantivo femenino",
            listOf(
                "Propensión a juzgar y tratar a los demás con afecto, comprensión y generosidad.",
                "Voluntad de hacer el bien a los semejantes."
            ),
            listOf("indulgencia", "bondad", "misericordia", "cordialidad"),
            listOf("malevolencia", "hostilidad", "rencor"),
            "Escuchó las dudas del novicio con infinita benevolencia pedagógica."
        )

        add(
            "bizarro",
            "Del it. bizzarro 'irascible, fogoso, extravagante'. En español clásico: valiente.",
            "adj. Adjetivo",
            listOf(
                "Valiente, esforzado, generoso y lúcido (acepción tradicional del español).",
                "Raro, extravagante o fuera de lo común (acepción admitida por influencia del francés y del inglés)."
            ),
            listOf("valiente", "esforzado", "gallardo", "extravagante", "singular"),
            listOf("cobarde", "apocado", "común", "ordinario"),
            "Afrontó el temporal con ánimo bizarro y resuelto."
        )

        // C
        add(
            "canon",
            "Del lat. canon, y este del gr. κανών (kanṓn 'regla, vara de medir').",
            "m. Sustantivo masculino",
            listOf(
                "Regla o precepto general comúnmente aceptado.",
                "Catálogo o lista de autores u obras tenidos por modélicos o fundamentales en una disciplina o cultura.",
                "En arte, proporción ideal de las medidas del cuerpo humano."
            ),
            listOf("regla", "norma", "precepto", "criterio", "modelo ejemplar"),
            listOf("anomalía", "excepción", "heterodoxia"),
            "Las tragedias de Shakespeare forman parte indiscutible del canon literario occidental."
        )

        add(
            "catarsis",
            "Del gr. κάθαρσις (kátharsis 'purificación, purga').",
            "f. Sustantivo femenino",
            listOf(
                "Entre los antiguos griegos, purificación o liberación de las pasiones en los espectadores por influjo del terror y la compasión trágicos.",
                "Liberación o purga de recuerdos o emociones reprimidas que produce un alivio interior profundo."
            ),
            listOf("purificación", "liberación", "desahogo", "redención emocional"),
            listOf("bloqueo", "represión", "estancamiento"),
            "Tras interpretar la última escena, el actor y el auditorio experimentaron una auténtica catarsis."
        )

        add(
            "cibernética",
            "Del gr. κυβερνητική (kybernētikḗ 'arte de gobernar o pilotar una nave').",
            "f. Sustantivo femenino",
            listOf(
                "Ciencia fundada por Norbert Wiener que estudia los sistemas de comunicación y control y los mecanismos de retroalimentación en las máquinas y en los seres vivos.",
                "Estructura formal de autorregulación y procesamiento informacional continuo."
            ),
            listOf("robótica", "teoría del control", "retroalimentación sistémica"),
            example = "AETHER está concebido como un sistema cibernético autónomo dotado de bucles de autoevaluación."
        )

        add(
            "cognición",
            "Del lat. cognitio, -ōnis, de cognoscĕre 'conocer'.",
            "f. Sustantivo femenino",
            listOf(
                "Acción o capacidad del ser vivo o del sistema inteligente para procesar información a partir de la percepción, el conocimiento adquirido y características subjetivas que permiten valorar la información.",
                "Conjunto de procesos mentales como memoria, lenguaje, razonamiento y toma de decisiones."
            ),
            listOf("conocimiento", "percepción", "razonamiento", "intelecto"),
            listOf("inconsciencia", "automatismo ciego"),
            "La arquitectura de MIND modela facetas de la cognición sintética mediante grafos dinámicos."
        )

        add(
            "conspicuo",
            "Del lat. conspicuus, derivado de conspicĕre 'divisar, mirar con atención'.",
            "adj. Adjetivo",
            listOf(
                "Ilustre, visible, sobresaliente y digno de atención.",
                "Que destaca por su relieve intelectual o posición destacada."
            ),
            listOf("ilustre", "notable", "insigne", "sobresaliente", "eminente"),
            listOf("ignoto", "mediocre", "oscuro", "vulgar"),
            "Varios de los más conspicuos matemáticos de Europa participaron en el simposio."
        )

        add(
            "crisol",
            "Del cat. oclus *croissol, y este del lat. croceus 'cruz'.",
            "m. Sustantivo masculino",
            listOf(
                "Recipiente de material refractario empleado para fundir sustancias a muy altas temperaturas.",
                "Lugar o situación donde concurren, se depuran y se mezclan diversas culturas, ideas o voluntades."
            ),
            listOf("recipiente de fundición", "depuratorio", "fusión", "amalgama"),
            example = "El Mediterráneo ha sido durante milenios un fecundo crisol de civilizaciones."
        )

        add(
            "cualidad",
            "Del lat. qualĭtas, -ātis, acuñado por Cicerón a partir de qualis 'de qué clase'.",
            "f. Sustantivo femenino",
            listOf(
                "Cada uno de los caracteres, naturales o adquiridos, que distinguen a las personas, a los seres vivos o a las cosas.",
                "Manera de ser de algo que produce un efecto determinado."
            ),
            listOf("propiedad", "atributo", "virtud", "característica", "rasgo"),
            listOf("defecto", "imperfección"),
            "La templanza y la agudeza reflexiva son cualidades esenciales en un buen filósofo."
        )

        // D
        add(
            "dialéctica",
            "Del lat. dialectĭca, y este del gr. διαλεκτική (dialektikḗ 'arte de dialogar').",
            "f. Sustantivo femenino (Filosofía)",
            listOf(
                "Arte de dialogar, argumentar y contrastar razonamientos opuestos para alcanzar una síntesis superior.",
                "En Hegel y Marx, método de razonamiento que postula el desarrollo de la realidad y del pensamiento a través de la contradicción (tesis, antítesis y síntesis)."
            ),
            listOf("argumentación", "debate", "lógica discursiva", "método socrático"),
            listOf("dogmatismo", "rigidez conceptual"),
            "La dialéctica platónica conduce al interlocutor a descubrir sus propias incoherencias."
        )

        add(
            "diatriba",
            "Del lat. diatriba, y este del gr. διατριβή (diatribḗ 'pasatiempo', 'discurso moral acusatorio').",
            "f. Sustantivo femenino",
            listOf(
                "Discurso o escrito violento e injurioso contra alguien o algo.",
                "Ataque verbal encendido cargado de reproches categóricos."
            ),
            listOf("invectiva", "filípica", "reprimenda", "censura ácida"),
            listOf("panegírico", "elogio", "alabanza", "apología"),
            "El columnista dedicó una feroz diatriba a la corrupción gubernamental."
        )

        add(
            "dilema",
            "Del lat. tardío dilemma, y este del gr. δίλημμα (dílēmma), de δι- 'dos' y λῆμμα 'premisa'.",
            "m. Sustantivo masculino",
            listOf(
                "Argumento formado por dos proposiciones contrarias de tal manera que, negada o concedida cualquiera de ellas, queda demostrado lo que se intenta probar.",
                "Situación en la que es necesario elegir entre dos opciones igualmente comprometidas, difíciles o desfavorables."
            ),
            listOf("disyuntiva", "encrucijada", "problema moral", "duda"),
            listOf("solución evidente", "certeza unívoca"),
            "El comandante se enfrentó al trágico dilema de salvar el convoy o proteger a los civiles."
        )

        add(
            "distopía",
            "Del gr. δυσ- (dys- 'mal, difícil') y τόπος (tópos 'lugar').",
            "f. Sustantivo femenino",
            listOf(
                "Representación ficticia de una sociedad futura cuyas características son indeseables, opresivas y deshumanizadas.",
                "Término opuesto a utopía que alerta sobre los excesos del autoritarismo y la hipervigilancia."
            ),
            listOf("antiutopía", "sociedad totalitaria", "pesadilla social"),
            listOf("utopía", "sociedad ideal"),
            "Novelas como '1984' de Orwell advirtieron de una distopía donde el lenguaje mismo es mutilado."
        )

        add(
            "dogma",
            "Del lat. dogma, y este del gr. δόγμα (dógma 'opinión, decreto, doctrina').",
            "m. Sustantivo masculino",
            listOf(
                "Proposición firme e innegable de una doctrina religiosa, filosófica o política, exigida como principio indiscutible.",
                "Creencia que se sostiene sin admitir examen crítico o evidencia refutadora."
            ),
            listOf("doctrina", "precepto inmutable", "creencia fija"),
            listOf("duda metódica", "escepticismo", "hipótesis refutable"),
            "La ciencia experimental sustituyó el dogma medieval por la verificación empírica constante."
        )

        // E
        add(
            "ecuanimidad",
            "Del lat. aequanimĭtas, -ātis, de aequus 'igual' y animus 'ánimo'.",
            "f. Sustantivo femenino",
            listOf(
                "Constancia y serenidad de ánimo que no se altera por los vaivenes de la fortuna o la emoción violenta.",
                "Imparcialidad de juicio que no se deja deslumbrar por prejuicios o afectos personales."
            ),
            listOf("serenidad", "imparcialidad", "justicia de criterio", "calma interior"),
            listOf("parcialidad", "desesperación", "vehemencia ciega"),
            "El magistrado dictó sentencia con admirable ecuanimidad y apego al derecho."
        )

        add(
            "egregio",
            "Del lat. egregius, de e 'fuera de' y grex, gregis 'rebaño, grey'. Literalmente: que sobresale de la masa común.",
            "adj. Adjetivo",
            listOf(
                "Insigne, ilustre, célebre y sumamente distinguido.",
                "Dicho de una persona: Que destaca de manera eminente por sus méritos superiores."
            ),
            listOf("ilustre", "insigne", "eminente", "célebre", "notable"),
            listOf("vulgar", "mediocre", "anónimo", "común"),
            "En la galería reposaban los bustos de los más egregios pensadores del Renacimiento."
        )

        add(
            "elocuencia",
            "Del lat. eloquentia, de elŏqui 'hablar con claridad y eficacia'.",
            "f. Sustantivo femenino",
            listOf(
                "Facultad de hablar o escribir de modo eficaz para deleitar, conmover o persuadir.",
                "Eficacia persuasiva de las palabras o de los gestos."
            ),
            listOf("oratoria", "retórica persuasiva", "facundia", "expresividad"),
            listOf("torpeza verbal", "laconismo", "balbuceo"),
            "Cicerón cautivó al Senado romano con la formidable elocuencia de sus Catilinarias."
        )

        add(
            "empatía",
            "Del gr. ἐμπάθεια (empátheia), de ἐν 'en' y πάθος 'emoción, padecimiento'.",
            "f. Sustantivo femenino",
            listOf(
                "Capacidad de identificarse afectiva y cognitivamente con los sentimientos y el estado mental de otro individuo.",
                "Disposición a ponerse en el lugar del prójimo para comprender su vivencia."
            ),
            listOf("compasión", "sintonía afectiva", "afinidad emocional", "comprensión"),
            listOf("indiferencia", "frialdad", "insensibilidad", "apatía"),
            "La empatía es el cimiento biológico y ético de la convivencia pacífica."
        )

        add(
            "entelequia",
            "Del gr. ἐντελέχεια (entelécheia), término aristotélico de ἐν τέλει ἔχειν 'poseer el fin en sí mismo'.",
            "f. Sustantivo femenino (Filosofía)",
            listOf(
                "En la filosofía de Aristóteles, estado de realización plena o actualidad acabada de un ser en contraposición a su mera potencia.",
                "Cosa irreal, ficticia o concebida de forma ideal que no tiene existencia fáctica comprobada."
            ),
            listOf("realización plena", "quimera", "ficción mental", "ideal abstracto"),
            listOf("potencia latente", "realidad fáctica"),
            "Creer que un sistema cerrado no incrementa su entropía sin aporte externo es una entelequia teórica."
        )

        add(
            "entropía",
            "Del gr. ἐν (en 'en') y τροπή (tropḗ 'transformación, vuelta'). Acuñado por Clausius en 1865.",
            "f. Sustantivo femenino (Física y Teoría de la Información)",
            listOf(
                "En termodinámica, magnitud que mide la parte no utilizable de la energía contenida en un sistema y que expresa el grado de desorden molecular del mismo.",
                "En teoría de la información de Shannon, medida de la incertidumbre o de la cantidad media de información contenida en un mensaje."
            ),
            listOf("desorden sistémico", "degradación energética", "incertidumbre informacional"),
            listOf("orden", "neguentropía", "organización"),
            "El segundo principio de la termodinámica dicta que la entropía de un sistema aislado jamás decrece."
        )

        add(
            "epistemología",
            "Del gr. ἐπιστήμη (epistḗmē 'ciencia, conocimiento verdadero') y -logía.",
            "f. Sustantivo femenino (Filosofía)",
            listOf(
                "Teoría o doctrina de los fundamentos, métodos y validez del conocimiento científico.",
                "Rama de la filosofía que examina qué es el conocimiento, cómo se adquiere y cuáles son sus límites."
            ),
            listOf("gnoseología", "teoría del conocimiento", "filosofía de la ciencia"),
            example = "Karl Popper revolucionó la epistemología contemporánea con el criterio de falsabilidad."
        )

        add(
            "epifanía",
            "Del lat. tardío epiphanīa, y este del gr. ἐπιφάνεια (epipháneia 'manifestación, aparición').",
            "f. Sustantivo femenino",
            listOf(
                "Manifestación, revelación o aparición súbita de una verdad trascendente o de una divinidad.",
                "Momento súbito de lucidez intuitiva donde se comprende de golpe una realidad compleja."
            ),
            listOf("revelación", "iluminación", "vislumbre súbito", "aparición"),
            listOf("ofuscación", "ceguera mental"),
            "Arquímedes en la tina experimentó una epifanía sobre la hidrostática que le hizo gritar '¡Eureka!'."
        )

        add(
            "equidad",
            "Del lat. aequĭtas, -ātis, de aequus 'igual'.",
            "f. Sustantivo femenino",
            listOf(
                "Propensión a dejarse guiar, o a fallar, por el sentimiento del deber o de la conciencia, más bien que por las prescripciones rigurosas de la justicia o por el texto terminante de la ley.",
                "Justicia natural atemperada por la prudencia y las circunstancias concretas de cada caso."
            ),
            listOf("justicia distributiva", "imparcialidad", "rectitud", "proporcionalidad"),
            listOf("iniquidad", "arbitrariedad", "parcialidad injusta"),
            "El juez aplicó la equidad para no perjudicar a quien actuó impulsado por estado de necesidad."
        )

        add(
            "estoicismo",
            "Del lat. Stoicismus, y este del gr. Στωικισμός, derivado de στοά (stoá 'pórtico'), pórtico donde Zenón enseñaba.",
            "m. Sustantivo masculino (Filosofía)",
            listOf(
                "Doctrina filosófica de Zenón de Citio y de los emperadores y pensadores romanos Séneca, Epicteto y Marco Aurelio, que defendía el dominio de las pasiones mediante la razón y la aceptación serena del destino.",
                "Fortaleza o resignación inalterable ante las dificultades y el dolor físico o moral."
            ),
            listOf("serenidad ante el destino", "autocontrol", "fortaleza moral"),
            listOf("hedonismo", "queja pueril", "desesperación"),
            "El estoicismo de Marco Aurelio enseñó a afrontar la peste y la traición con deber y sosiego interior."
        )

        add(
            "etimología",
            "Del lat. etymologĭa, y este del gr. ἐτυμολογία (etymología), de ἔτυμος 'verdadero' y -logía.",
            "f. Sustantivo femenino (Lingüística)",
            listOf(
                "Origen de las palabras, de su cronología, de su incorporación a un idioma, así como de la evolución de su forma y de su significado.",
                "Especialidad lingüística que estudia el linaje histórico de los vocablos."
            ),
            listOf("raíz histórica", "origen léxico", "filología diacrónica"),
            example = "Conocer la etimología latina o griega de un término ilumina su acepción precisa en el español actual."
        )

        add(
            "exégesis",
            "Del gr. ἐξήγησις (exḗgēsis 'explicación, narración, interpretación'), de ἐξηγεῖσθαι 'extraer, guiar'.",
            "f. Sustantivo femenino",
            listOf(
                "Explicación, interpretación crítica y objetiva de un texto, especialmente de las Sagradas Escrituras o de leyes jurídicas complejas."
            ),
            listOf("interpretación", "hermenéutica", "análisis crítico", "glosa"),
            example = "El jurista realizó una minuciosa exégesis del articulado constitucional para dilucidar la voluntad del legislador."
        )

        // F
        add(
            "falacia",
            "Del lat. fallacia, derivado de fallax 'engañoso', de fallĕre 'engañar'.",
            "f. Sustantivo femenino (Lógica)",
            listOf(
                "Engaño, fraude o mentira con que se intenta dañar o seducir a alguien.",
                "En lógica, razonamiento o argumento formalmente erróneo o tramposo que tiene apariencia de verdad y validez (ej. falacia ad hominem, ad verecundiam)."
            ),
            listOf("sofisma", "engaño", "paralogismo", "ardid retórico"),
            listOf("silogismo válido", "verdad demostrada"),
            "Atacar al orador en lugar de sus premisas es una típica falacia 'ad hominem'."
        )

        add(
            "fenomenología",
            "Del gr. φαινόμενον (phainómenon 'lo que aparece') y -logía. Acuñado por Lambert y canonizado por Husserl.",
            "f. Sustantivo femenino (Filosofía)",
            listOf(
                "Método y corriente filosófica iniciada por Edmund Husserl que propone investigar y describir los fenómenos de la conciencia tal como se manifiestan en ella, suspendiendo todo juicio sobre su existencia externa (epojé)."
            ),
            listOf("análisis de la conciencia", "experiencia subjetiva pura"),
            example = "Merleau-Ponty aplicó la fenomenología al estudio del cuerpo vivido y la percepción sensorial."
        )

        add(
            "flemático",
            "Del lat. phlegmatĭcus, y este del gr. φλεγματικός (phlegmatikós), de φλέγμα 'flema'.",
            "adj. Adjetivo",
            listOf(
                "Perteneciente a la flema en la teoría humoral antigua.",
                "Tardo y lento en las acciones, pero que no pierde la calma ni la tranquilidad en las situaciones más apremiantes."
            ),
            listOf("impasible", "calmoso", "sereno", "imperturbable", "parsimonioso"),
            listOf("colérico", "apasionado", "vehemente", "impulsivo"),
            "Con humor flemático y sin levantar la voz, desactivó el conato de motín en la sala."
        )

        // H
        add(
            "hermenéutica",
            "Del gr. ἑρμηνευτική (hermēneutikḗ 'arte de interpretar'), derivado de Hermes, mensajero de los dioses.",
            "f. Sustantivo femenino",
            listOf(
                "Arte o técnica de interpretar textos, especialmente los sagrados, literarios o jurídicos.",
                "En filosofía contemporánea (Gadamer, Ricoeur), corriente que concibe la existencia humana como una interpretación continua del sentido del mundo."
            ),
            listOf("interpretación", "exégesis", "desciframiento de sentido"),
            example = "La hermenéutica filosófica postula que no hay hechos puros sin horizonte previo de comprensión."
        )

        add(
            "heurística",
            "Del gr. εὑρίσκειν (heurískein 'hallar, inventar, descubrir'). Misma raíz que 'eureka'.",
            "f. Sustantivo femenino",
            listOf(
                "Arte o técnica de la búsqueda, la invención y el descubrimiento.",
                "En computación y psicología, conjunto de reglas prácticas, atajos mentales o métodos simplificados que permiten resolver problemas rápidamente sin garantizar una solución matemáticamente óptima."
            ),
            listOf("método de descubrimiento", "atajo mental", "estrategia exploratoria"),
            listOf("algoritmo exhaustivo", "fuerza bruta"),
            "AETHER combina heurísticas de razonamiento con restricciones lógicas de VERITAS para responder con agilidad."
        )

        add(
            "hipertexto",
            "De hiper- y texto.",
            "m. Sustantivo masculino (Informática)",
            listOf(
                "Texto estructurado que contiene enlaces interactivos (hipervínculos) hacia otros textos o documentos, permitiendo una lectura no lineal y conectada en red."
            ),
            listOf("texto interactivo", "red documental"),
            example = "El nacimiento de la World Wide Web en 1989 se basó en el protocolo del hipertexto."
        )

        // I
        add(
            "ignoto",
            "Del lat. ignōtus, de in- (negación) y (g)nōtus 'conocido'.",
            "adj. Adjetivo",
            listOf(
                "No conocido ni descubierto; oculto o inexplorado."
            ),
            listOf("desconocido", "inexplorado", "oculto", "secreto", "recóndito"),
            listOf("notorio", "conocido", "familiar", "conspicuo"),
            "Los navegantes del siglo XVI se adentraron en mares ignotos con frágiles carabelas."
        )

        add(
            "inmarcesible",
            "Del lat. inmarcescibĭlis, de in- (negación) y marcescĕre 'marchitarse'.",
            "adj. Adjetivo",
            listOf(
                "Que no se puede marchitar.",
                "Perpetuo, imperecedero, que no pierde su frescura, vigor o belleza con el paso del tiempo."
            ),
            listOf("imperecedero", "inmortal", "eterno", "incorruptible"),
            listOf("marchito", "efímero", "caduco", "perecedero"),
            "La gloria de su heroísmo moral pervivirá con brillo inmarcesible en la memoria colectiva."
        )

        add(
            "introspección",
            "Del lat. introspicĕre 'mirar hacia adentro', de intro- y specĕre 'mirar'.",
            "f. Sustantivo femenino",
            listOf(
                "Mirada interior dirigida a los propios estados de conciencia, pensamientos y sentimientos.",
                "Método reflexivo mediante el cual un sujeto examina sus vivencias psíquicas."
            ),
            listOf("autoexamen", "reflexión interna", "meditación sobre sí mismo"),
            listOf("extrospección", "dispersión externa"),
            "El módulo MIND efectúa ciclos periódicos de introspección para evaluar el sesgo y la coherencia de AETHER."
        )

        add(
            "invectiva",
            "Del lat. tardío invectīva, derivado de invehĕre 'arremeter contra'.",
            "f. Sustantivo femenino",
            listOf(
                "Discurso o escrito agrio, áspero y punzante contra una persona o institución."
            ),
            listOf("diatriba", "ataque verbal", "filípica", "reproche"),
            listOf("elogio", "loa", "laudatio"),
            "Cervantes dirigió sutiles invectivas contra las novelas de caballerías artificiosas en el prólogo del Quijote."
        )

        // L
        add(
            "lenguaje",
            "Del provenzal lenguatge, y este del lat. lingua.",
            "m. Sustantivo masculino",
            listOf(
                "Facultad del ser humano de expresarse y comunicarse con los demás a través del sonido articulado o de otros sistemas de signos.",
                "Conjunto de signos y reglas que utiliza una comunidad para comunicarse (lengua o idioma).",
                "En informática, sistema formal de escritura para codificar instrucciones interpretables por una computadora."
            ),
            listOf("idioma", "código comunicativo", "sistema semiótico", "habla"),
            example = "El lenguaje no solo transmite el pensamiento, sino que prefigura los límites de nuestro mundo observable."
        )

        add(
            "lógica",
            "Del lat. logĭca, y este del gr. λογική (logikḗ), derivado de λόγος (lógos 'razón, palabra, pensamiento').",
            "f. Sustantivo femenino",
            listOf(
                "Ciencia que expone las leyes, modos y formas de las proposiciones en relación con su verdad o falsedad formal.",
                "Estructura o método de razonar en el que las ideas se suceden de forma coherente y sin contradicciones intrínsecas."
            ),
            listOf("razonamiento", "dialéctica formal", "coherencia conceptual"),
            listOf("incoherencia", "absurdo", "desvarío"),
            "Las reglas de inferencia de la lógica de primer orden garantizan que de premisas verdaderas solo emanen conclusiones verdaderas."
        )

        // M
        add(
            "melifluo",
            "Del lat. mellifluus, compuesto de mel, mellis 'miel' y fluĕre 'fluir'. Literalmente: que destila miel.",
            "adj. Adjetivo",
            listOf(
                "Dulce, suave, delicado y tierno en el trato o en la manera de hablar.",
                "Excesiva o fingidamente dulce y zalamero."
            ),
            listOf("dulzón", "almibarado", "zalamero", "untuoso", "suave"),
            listOf("acre", "áspero", "mordaz", "bronco"),
            "Desconfiaba de aquel negociador de voz meliflua y promesas desmesuradas."
        )

        add(
            "metacognición",
            "De meta- ('más allá') y cognición.",
            "f. Sustantivo femenino (Psicología y Ciencias Cognitivas)",
            listOf(
                "Capacidad de reflexionar sobre los propios procesos de pensamiento y la forma en que se aprende.",
                "Monitoreo consciente y autorregulación del propio desempeño cognitivo."
            ),
            listOf("conocimiento del pensamiento", "autorregulación cognitiva"),
            example = "La metacognición permite a un agente inteligente darse cuenta de cuándo una respuesta suya carece de certeza empírica."
        )

        add(
            "metáfora",
            "Del lat. metaphŏra, y este del gr. μεταφορά (metaphorá 'traslación'), de μεταφέρειν 'trasladar'.",
            "f. Sustantivo femenino (Retórica)",
            listOf(
                "Traslación del sentido recto de una voz a otro figurado, en virtud de una comparación tácita fundada en una semejanza (ej. 'las perlas de tu boca' por los dientes).",
                "Tropo que identifica un término real con otro imaginario para iluminar una propiedad oculta."
            ),
            listOf("traslación alegórica", "tropo", "símil implícito"),
            example = "Decir que 'el tiempo es oro' es una metáfora cotidiana que equipara la temporalidad con la riqueza escasa."
        )

        // N
        add(
            "neguentropía",
            "De negativo y entropía (entropía negativa). Término acuñado por Erwin Schrödinger en 1944.",
            "f. Sustantivo femenino (Física y Biología)",
            listOf(
                "Entropía negativa. Medida del orden, organización y estructuración que un sistema vivo o inteligente importa de su entorno para contrarrestar la tendencia natural al desorden termodinámico."
            ),
            listOf("orden sintrópico", "estructuración activa"),
            listOf("entropía", "degradación térmica"),
            "La vida se mantiene consumiendo neguentropía del medio ambiente, retardando el equilibrio inerte."
        )

        // O
        add(
            "ontología",
            "Del gr. ὤν, ὄντος (ṓn, óntos 'el ser, lo que es') y -logía.",
            "f. Sustantivo femenino (Filosofía)",
            listOf(
                "Parte de la metafísica que trata del ser en general y de sus propiedades trascendentales.",
                "En ciencia computacional y web semántica, especificación formal y explícita de una conceptualización compartida (clases, relaciones e individuos de un dominio)."
            ),
            listOf("metafísica del ser", "esquema conceptual formal"),
            example = "La ontología formal permite relacionar entidades del mundo con axiomas computables."
        )

        add(
            "oxímoron",
            "Del gr. ὀξύμωρον (oxýmōron), de ὀξύς (oxýs 'agudo, punzante') y μωρός (mōrós 'necio, tonto').",
            "m. Sustantivo masculino (Retórica)",
            listOf(
                "Combinación en una misma estructura sintáctica de dos palabras o expresiones de significado opuesto que dan lugar a un sentido nuevo y poético (ej. 'un silencio elocuente', 'fuego helado', 'oscura claridad')."
            ),
            listOf("paradoja verbal", "antítesis sintáctica"),
            example = "El célebre 'sosiego turbulento' de los poetas místicos es un oxímoron perfecto."
        )

        // P
        add(
            "panegírico",
            "Del lat. panegyrĭcus, y este del gr. πανηγυρικός (panēgyrikós 'discurso ante la asamblea general').",
            "m. Sustantivo masculino",
            listOf(
                "Discurso solemne o composición literaria en alabanza y encumbramiento público de una persona o colectividad.",
                "Elogio desmedido o ditirambo."
            ),
            listOf("elogio", "loa", "encomio", "laudatio", "alabanza"),
            listOf("diatriba", "vituperio", "invectiva", "censura"),
            "Pronunció un emotivo panegírico en honor a los pioneros de la vacuna contra la poliomielitis."
        )

        add(
            "paradigma",
            "Del lat. tardío paradigma, y este del gr. παράδειγμα (parádeigma 'modelo, ejemplo').",
            "m. Sustantivo masculino",
            listOf(
                "Ejemplo o ejemplar de algo.",
                "Teoría o conjunto de teorías cuyo núcleo central se acepta sin cuestionar y que suministra la base y modelo para resolver problemas y avanzar en el conocimiento (Thomas Kuhn).",
                "En lingüística, conjunto de formas que adopta una palabra en sus variaciones gramaticales (flexión)."
            ),
            listOf("modelo", "patrón conceptual", "arquetipo", "marco teórico"),
            listOf("anomalía", "ruptura epistemológica"),
            "La mecánica cuántica provocó un cambio de paradigma radical respecto al determinismo laplaciano."
        )

        add(
            "perspicaz",
            "Del lat. perspĭcax, -ācis, de perspicĕre 'mirar a través, penetrar con la vista'.",
            "adj. Adjetivo",
            listOf(
                "Que tiene la vista muy aguda y de gran alcance.",
                "Dicho de una persona: Muy aguda, sagaz y penetrante de entendimiento, capaz de percibir lo que otros pasan por alto."
            ),
            listOf("sagaz", "agudo", "penetrante", "lúcido", "avispado"),
            listOf("torpe", "obtuso", "cándido", "ingenuo"),
            "Con mirada perspicaz, advirtió al instante una grieta en la argumentación contraria."
        )

        add(
            "pragmática",
            "Del lat. pragmatĭcus, y este del gr. πραγματικός, de πρᾶγμα (prâgma 'hecho, acción').",
            "f. Sustantivo femenino (Lingüística)",
            listOf(
                "Disciplina lingüística que estudia el lenguaje en su relación con los usuarios y las circunstancias de la comunicación (contexto, intenciones, actos de habla e inferencias no explícitas)."
            ),
            listOf("lingüística contextual", "teoría de los actos de habla"),
            example = "La pragmática explica por qué la frase 'hace frío aquí' se interpreta comúnmente como la petición de cerrar una ventana."
        )

        add(
            "prolijo",
            "Del lat. prolixus 'dilatado, extendido', de pro- y laxus 'ancho, flojo'.",
            "adj. Adjetivo",
            listOf(
                "Largo, dilatado con exceso o minucioso en demasía.",
                "Dicho de una persona: Cuidadosa y esmerada hasta el menor detalle."
            ),
            listOf("minucioso", "detallado", "extenso", "exhaustivo", "esmerado"),
            listOf("lacónico", "escueto", "sucinto", "breve"),
            "Redactó un prolijo informe pericial que no dejaba cabo suelto sobre el siniestro."
        )

        // Q
        add(
            "quimera",
            "Del lat. Chimaera, y este del gr. Χίμαιρα (Chímaira), monstruo fabuloso con cabeza de león, vientre de cabra y cola de dragón.",
            "f. Sustantivo femenino",
            listOf(
                "Monstruo mitológico que vomitaba llamas.",
                "Aquello que se propone a la imaginación como posible o verdadero, no siéndolo.",
                "Sueño o ilusión sin fundamento real; fantasía inalcanzable."
            ),
            listOf("ilusión", "utopía irrealizable", "fantasía", "espejismo"),
            listOf("realidad fáctica", "certeza comprobable"),
            "Alcanzar la velocidad infinita mediante propulsión química es una pura quimera."
        )

        // R
        add(
            "resiliencia",
            "Del ingl. resilience, y este del lat. resiliens, -entis, participio de resilīre 'rebotar, volver atrás'.",
            "f. Sustantivo femenino",
            listOf(
                "En física de materiales, capacidad de un material elástico para absorber y recuperar su forma original tras cesar la presión que lo deforma.",
                "En psicología, capacidad humana de asumir con flexibilidad situaciones límite, sobreponerse al dolor emocional y salir fortalecido de la adversidad."
            ),
            listOf("fortaleza anímica", "elasticidad adaptativa", "tenacidad"),
            listOf("fragilidad", "vulnerabilidad", "quebrantamiento"),
            "La resiliencia de la población civil tras el terremoto asombró a los equipos de auxilio internacional."
        )

        // S
        add(
            "semántica",
            "Del gr. σημαντικός (sēmantikós 'significativo'), de σημαίνειν (sēmaínein 'significar').",
            "f. Sustantivo femenino (Lingüística y Lógica)",
            listOf(
                "Estudio del significado de los signos lingüísticos y de sus combinaciones.",
                "Relación entre las palabras y las entidades o conceptos del mundo que denotan."
            ),
            listOf("estudio del significado", "denotación y connotación"),
            listOf("sintaxis pura", "forma desprovista de sentido"),
            "Una frase puede ser sintácticamente impecable pero carecer por completo de coherencia semántica."
        )

        add(
            "serendipia",
            "Adaptación del ingl. serendipity, término acuñado por Horace Walpole en 1754 a partir del cuento persa 'Los tres príncipes de Serendib' (antiguo nombre de Sri Lanka).",
            "f. Sustantivo femenino",
            listOf(
                "Hallazgo o descubrimiento afortunado, valioso e inesperado que se produce de manera accidental cuando se estaba buscando otra cosa distinta."
            ),
            listOf("hallazgo casual", "chiripa científica", "carambola afortunada"),
            listOf("búsqueda infructuosa", "predeterminación estricta"),
            "El descubrimiento del velcro tras un paseo campestre con el perro fue una clásica serendipia de la ingeniería."
        )

        add(
            "sinécdoque",
            "Del lat. synecdŏche, y este del gr. συνεκδοχή (synekdochḗ 'comprensión de una cosa por otra').",
            "f. Sustantivo femenino (Retórica)",
            listOf(
                "Tipo de metonimia consistente en designar el todo por la parte o la parte por el todo, la especie por el género o el género por la especie (ej. 'veinte primaveras' por años, 'el hombre' por la humanidad, 'ganarse el pan' por el sustento)."
            ),
            listOf("tropo de inclusión", "metonimia cuantitativa"),
            example = "Decir 'las velas cruzaron el océano' en lugar de 'los barcos' es una clásica sinécdoque poética."
        )

        add(
            "solipsismo",
            "Del lat. solus 'solo' e ipse 'mismo'.",
            "m. Sustantivo masculino (Filosofía)",
            listOf(
                "Forma radical de subjetivismo según la cual solo existe el yo consciente y sus propias percepciones, siendo imposible demostrar la existencia real del mundo exterior o de otras mentes."
            ),
            listOf("subjetivismo radical", "aislamiento metafísico"),
            listOf("realismo ingenuo", "intersubjetividad"),
            "Descartes superó la amenaza del solipsismo demostrando la veracidad divina como garantía del mundo externo."
        )

        // T
        add(
            "taciturno",
            "Del lat. taciturnus, de tacĭtus 'callado, silencioso'.",
            "adj. Adjetivo",
            listOf(
                "Callado, silencioso, que le molesta hablar.",
                "Triste, melancólico o retraído de ánimo."
            ),
            listOf("silencioso", "introvertido", "melancólico", "reservado"),
            listOf("locuaz", "charlatán", "comunicativo", "jovial"),
            "El forastero permaneció taciturno en un rincón de la taberna, observando sin proferir palabra."
        )

        add(
            "teleología",
            "Del gr. τέλος, τέλεος (télos, téleos 'fin, meta, propósito') y -logía.",
            "f. Sustantivo femenino (Filosofía)",
            listOf(
                "Doctrina de las causas finales o del fin hacia el cual tienden los seres y los procesos del universo.",
                "Explicación de un fenómeno en términos del propósito que cumple y no solo de las causas antecedentes que lo originaron."
            ),
            listOf("doctrina de la finalidad", "causalidad final"),
            listOf("mecanicismo ciego", "azar estocástico"),
            "Aristóteles sostenía una visión teleológica de la naturaleza: todo órgano existe con vistas a una función."
        )

        // U
        add(
            "utopía",
            "Del gr. οὐ (ou 'no') y τόπος (tópos 'lugar'). Término acuñado por Santo Tomás Moro en 1516 para su obra célebre.",
            "f. Sustantivo femenino",
            listOf(
                "Plan, proyecto o doctrina ideal y atrayente que parece sumamente deseable pero que en el momento de su formulación se considera irrealizable.",
                "País o comunidad imaginaria dotada de una organización política, legal y económica perfecta."
            ),
            listOf("ideal irrealizable", "quimera benévola", "quimera social"),
            listOf("distopía", "realidad fáctica cruda"),
            "Las utopías renacentistas sirvieron de espejo crítico para denunciar las injusticias de las monarquías feudales."
        )

        // V
        add(
            "verdad",
            "Del lat. verĭtas, -ātis.",
            "f. Sustantivo femenino",
            listOf(
                "Conformidad de las cosas con el concepto que de ellas forma la mente.",
                "Conformidad de lo que se dice con lo que se siente o se piensa.",
                "Propiedad que tiene una proposición o enunciado de coincidir con el estado real de los hechos (teoría de la correspondencia)."
            ),
            listOf("certeza", "veracidad", "realidad comprobada", "autenticidad"),
            listOf("mentira", "falsedad", "ilusión", "engaño"),
            "VERITAS evalúa cada proposición contra hechos rigurosamente contrastados antes de otorgarle el rango de verdad."
        )

        add(
            "vituperio",
            "Del lat. vituperium, de vituperāre 'censurar, vituperar'.",
            "m. Sustantivo masculino",
            listOf(
                "Acción o circunstancia que causa afrenta o deshonra pública.",
                "Palabra o expresión con que se reprende o censura acerbamente a alguien."
            ),
            listOf("reproche", "deshonra", "baldón", "censura", "ignominia"),
            listOf("alabanza", "ensalzamiento", "encomio"),
            "Soportó el vituperio de sus adversarios con la dignidad de quien sabe que la historia le dará la razón."
        )

        // Z
        add(
            "zozobra",
            "De zozobrar.",
            "f. Sustantivo femenino",
            listOf(
                "Inquietud, aflicción y congoja del ánimo producida por la incertidumbre o el temor a un mal inminente.",
                "En náutica, peligro de naufragar por vuelco o hundimiento del buque."
            ),
            listOf("inquietud", "angustia", "desasosiego", "ansiedad", "tribulación"),
            listOf("calma", "sosiego", "ataraxia", "serenidad"),
            "La zozobra de la espera se disipó cuando el telégrafo confirmó que la expedición estaba a salvo."
        )
    }
}
