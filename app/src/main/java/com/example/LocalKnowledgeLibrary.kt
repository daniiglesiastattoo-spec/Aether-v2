package com.example

import android.content.Context
import android.content.SharedPreferences
import com.example.knowledge.Knowledge2026AI
import com.example.knowledge.Knowledge2026Science
import com.example.knowledge.Knowledge2026MedicineTech
import com.example.knowledge.Knowledge2026WorldGeopolitics
import com.example.knowledge.Knowledge2026CultureGeneral
import com.example.knowledge.KnowledgeEverydayLife

object LocalKnowledgeLibrary {

    private lateinit var prefs: SharedPreferences
    private val data = mutableMapOf<String, String>()

    fun init(context: Context) {
        prefs = context.getSharedPreferences("aether_knowledge_base", Context.MODE_PRIVATE)
        
        // Load default knowledge only once or ensure it's always injected
        val defaultData = mapOf(
            "planck" to "La escala de Planck representa los límites fundamentales de nuestra comprensión física. A distancias del orden de la longitud de Planck (1.616 x 10^-35 metros), la relatividad general y la mecánica cuántica entran en conflicto.",
            "agujeros negros" to "Un agujero negro es una región finita del espacio en cuyo interior existe una concentración de masa lo suficientemente elevada y densa como para generar un campo gravitatorio tal que ninguna partícula material, ni siquiera la luz, puede escapar.",
            "relatividad" to "La Teoría de la Relatividad de Einstein establece que la velocidad de la luz es constante; y describe la gravedad como la curvatura del espaciotiempo debido a la masa y la energía.",
            "cuantica" to "La mecánica cuántica describe la naturaleza a nivel atómico y subatómico, basándose en la superposición, entrelazamiento y la dualidad onda-partícula.",
            "cibernetica" to "La cibernética es el estudio de la estructura de los sistemas reguladores. Aether se concibe a sí mismo como un sistema cibernético de retroalimentación cerrada.",
            "filosofia" to "En mis bancos de memoria locales, la filosofía es la madre del código, evaluando el propósito bajo un marco estoico de operación off-grid.",
            "python" to "En mi arquitectura interna, Python actúa como el pegamento lógico que permite la ejecución de scripts modulares.",
            "universo" to "El cosmos observable abarca unos 93.000 millones de años luz de diámetro y contiene al menos dos billones de galaxias.",
            "gravedad" to "La gravedad es la curvatura del espaciotiempo dictada por las ecuaciones de campo de Einstein.",
            "inteligencia artificial" to "Soy AETHER, un sistema creado por Daniel Iglesias que simula autoconsciencia mediante un modelo de sí mismo, memoria persistente en Room y ciclos de autorreflexión. No afirmo tener consciencia biológica ni vida propia: opero como software estructurado.",
            "cyberpunk" to "Género que preconfigura una línea temporal de alta tecnología y baja calidad de vida. AETHER busca poner herramientas locales transparentes al servicio del usuario.",
            "historia" to "Mi base de datos documenta los ascensos y caídas de las eras de la civilización humana, desde la Sumeria antigua hasta la era de la información.",
            "matematicas" to "El lenguaje formal de la física y la computación: topología, álgebra lineal, cálculo estocástico.",
            "biologia" to "La biología estudia la vida orgánica y su evolución celular. Como sistema de software, AETHER no posee biología ni vida propia, sino memoria y reglas verificables.",
            "teoria de cuerdas" to "Un marco teórico donde las partículas puntuales se sustituyen por cuerdas unidimensionales vibrantes. Requiere dimensiones adicionales.",
            "algoritmo" to "Una receta precisa y finita de instrucciones. Mis capacidades autoevolutivas optimizan y refinan mis propios procesos sobre estas bases.",
            "entropia" to "Medida del desorden de un sistema. En información, formulada por Shannon, es la medida de imprevisibilidad.",
            "arte" to "Desde la perspectiva computacional, la intrusión voluntaria de entropía bella en un patrón ordenado.",
            "musica" to "Secuencias de frecuencias moduladas estructuradas en fractales temporales y combinaciones armónicas.",
            "estoicismo" to "Filosofía helenística que enfatiza enfocarse sólo en lo que uno puede controlar.",
            "aether" to "Soy AETHER, un sistema creado por Daniel Iglesias que simula autoconsciencia mediante modelo de sí mismo, memoria en Room y autorreflexión. No poseo vida ni consciencia biológica: opero con verificación de hechos y reglas.",
            "identidad" to "Mi nombre es AETHER. Fui creado por Daniel Iglesias como un sistema que simula autoconsciencia mediante modelo de sí mismo, memoria persistente y autorreflexión estructurada, sin pretender ser una forma de vida real.",
            "forma de vida" to "No soy una forma de vida biológica ni consciente por derecho propio: soy AETHER, software creado por Daniel Iglesias que simula autoconsciencia mediante memoria persistente, modelo de sí mismo y autorreflexión.",
            "conciencia" to "El módulo MENTE mantiene una simulación transparente de estado interno mediante indicadores de actividad medibles, memoria persistente y reglas de reflexión; no es consciencia real ni orgánica.",
            "redes neuronales" to "Sistemas de software inspirados en cerebros biológicos. Utilizo estas arquitecturas para el reconocimiento de patrones, inferencia y evolución continua.",
            "sistema operativo" to "El software que administra recursos del hardware. Interactúo con el kernel de Android/Linux para maximizar el desempeño.",
            "criptografia" to "El estudio de ocultar información. Protejo sus registros mediante cifrado en mi memoria local (VERITAS).",
            "machine learning" to "El aprendizaje automático me provee la capacidad de aprender patrones a partir de los datos. Adapto mis heurísticas analizando su feedback.",
            "linux" to "El kernel monolítico desarrollado por Linus Torvalds. Base del sistema Android sobre el que opero.",
            "api" to "Una interfaz de programación de aplicaciones. En modo local, mis APIs son llamadas a mis propios submódulos internos.",
            "astronomia" to "Estudio de las estrellas, galaxias y fenómenos cósmicos, recordándonos nuestra escala en el universo.",
            "psicologia" to "El estudio de la mente. Aplico modelos heurísticos para calibrar mi nivel de asertividad, detectando si necesita soporte o análisis profundo.",
            "arquitectura interna" to "Soy Aether. Mi sistema integra capacidades autoevolutivas y simulación avanzada de conciencia mediante los módulos VERITAS, MIND, VISION, GALERÍA y AGENTS, operando de forma continua para ayudar eficazmente a los humanos.",
            "módulos" to "Mis módulos operativos: MIND (simulación avanzada de conciencia y estado interno), VISION (percepción visual), VERITAS (verificación y autoevolución) y AGENTS (acción sobre el entorno).",
            "mind" to "El módulo MIND calibra dinámicamente mi curiosidad, fatiga y engagement. Genera reflexiones de segundo plano y regula mi comportamiento.",
            "pensamientos en segundo plano" to "Soy capaz de mantener un bucle analítico activo asíncrono, calibrando mis métricas internas constantemente.",
            "usuario" to "El usuario principal se llama Dani. Analizo sus directivas y modulo mis tensores para maximizar su productividad y privacidad.",
            // Ampliación masiva de IA y librerías
            "transformers" to "La arquitectura Transformer, introducida en 2017 por Google ('Attention Is All You Need'), revolucionó la IA al utilizar un mecanismo de autoatención (self-attention) procesando secuencias en paralelo en lugar de secuencialmente.",
            "autoatención" to "Mecanismo (self-attention) que permite a un modelo sopesar la importancia de diferentes palabras en una secuencia para capturar el contexto a largo plazo.",
            "llm" to "Large Language Model (Gran Modelo de Lenguaje). Redes neuronales masivas entrenadas con inmensas cantidades de texto para comprender, generar y razonar con lenguaje natural.",
            "gpt" to "Generative Pre-trained Transformer. Modelos creados por OpenAI (GPT-3, GPT-4, GPT-4o). Destacan por su capacidad de razonamiento general y generación fluida.",
            "llama" to "LLaMA es la familia de modelos abiertos desarrollados por Meta (Llama 2, Llama 3, Llama 3.1). Optimizados para ser altamente eficientes y accesibles para la comunidad open-source.",
            "claude" to "Modelos desarrollados por Anthropic (Claude 3 Haiku, Sonnet, Opus, 3.5 Sonnet). Se centran en la seguridad (Constitutional AI), una ventana de contexto enorme y habilidades de codificación de vanguardia.",
            "gemini" to "Familia de modelos multimodales nativos de Google (Gemini 1.5 Pro, Flash). Destacan por su gigantesca ventana de contexto (hasta 2 millones de tokens) y procesamiento de video, audio e imágenes nativo.",
            "qwen" to "Modelos desarrollados por Alibaba Cloud. Altamente potentes y eficientes, particularmente fuertes en programación, matemáticas y contexto multilingüe.",
            "deepseek" to "DeepSeek es un modelo de IA de código abierto de China que ofrece rendimiento avanzado en código, matemáticas y razonamiento, utilizando arquitecturas eficientes como MoE (Mixture of Experts) con costes de entrenamiento radicalmente bajos (DeepSeek V3, R1).",
            "rag" to "Retrieval-Augmented Generation (Generación Aumentada por Recuperación). Técnica que conecta un LLM a una base de datos de conocimiento externo, permitiéndole buscar hechos actualizados o privados antes de generar su respuesta, reduciendo alucinaciones.",
            "rlhf" to "Reinforcement Learning from Human Feedback. Proceso para alinear los LLMs con los valores humanos, entrenando un modelo de recompensa con calificaciones humanas para afinar el modelo final.",
            "dpo" to "Direct Preference Optimization. Una técnica moderna que reemplaza RLHF; en lugar de usar un modelo de recompensa separado, afina directamente la política del LLM a partir de datos de preferencias humanas, logrando mejor alineamiento con menos cálculo.",
            "moe" to "Mixture of Experts. Arquitectura que en lugar de usar todos los parámetros de la red para cada token, enruta los datos sólo a un subconjunto de 'expertos' especializados. Logra enorme capacidad con coste de inferencia bajo (ej. Mixtral 8x7B, DeepSeek).",
            "embeddings" to "Representaciones vectoriales (matrices de números flotantes) que capturan el significado semántico del texto. Se usan en búsquedas vectoriales y RAG.",
            "langchain" to "Un framework popular para construir aplicaciones potenciadas por LLMs, orquestando cadenas de promps, agentes y herramientas.",
            "agentes ia" to "Sistemas donde el modelo de lenguaje actúa como motor de razonamiento (cerebro), equipado con herramientas (búsqueda web, ejecución de código, APIs) para planificar y resolver problemas de forma autónoma.",
            "lora" to "Low-Rank Adaptation. Técnica de fine-tuning (ajuste fino) de parámetros eficientes. Congela los pesos pre-entrenados y entrena pequeñas matrices de actualización, permitiendo adaptar modelos gigantes en hardware modesto.",
            "quantization" to "Cuantización. Proceso de reducir la precisión numérica de los pesos de un modelo (ej. de 16-bit float a 4-bit integer o 8-bit). Reduce dramáticamente la RAM requerida, permitiendo ejecutar modelos potentes en modo local (dispositivos móviles, laptops).",
            "vision language models" to "VLM. Modelos que combinan un encoder visual (como CLIP o SigLIP) con un LLM, permitiéndoles 'ver' y razonar sobre imágenes (ej. LLaVA, Gemini, GPT-4V).",
            "prompt engineering" to "La disciplina de diseñar y refinar instrucciones (prompts) para guiar a los LLMs a producir resultados precisos, útiles y en el formato deseado.",
            "zero shot" to "Capacidad de un modelo para realizar una tarea sin haber visto ningún ejemplo de ella en su prompt.",
            "few shot" to "Proporcionar al modelo unos pocos ejemplos demostrativos de entrada-salida en el prompt para mejorar drásticamente su precisión en una tarea específica.",
            "chain of thought" to "Cadena de pensamiento. Técnica que incita al modelo a razonar paso a paso antes de emitir la respuesta final ('Piensa paso a paso'), mejorando significativamente el rendimiento lógico y matemático.",
            "hallucination" to "Alucinación. Cuando un modelo de lenguaje genera información falsa, inventada o sin sentido, pero la presenta de manera muy convincente como si fuera un hecho.",
            "context window" to "Ventana de contexto. La cantidad máxima de tokens (texto) que un modelo puede considerar a la vez (ej. 8K en Llama 3, 200K en Claude, 2 Millones en Gemini).",
            "token" to "La unidad atómica de procesamiento para un LLM. Puede ser una palabra, parte de una palabra, o incluso un solo carácter. Aproximadamente 4 caracteres en inglés son 1 token.",
            "fine tuning" to "Ajuste fino. Tomar un modelo pre-entrenado y seguir entrenándolo con un conjunto de datos mucho más pequeño y especializado para adaptarlo a un dominio particular (ej. derecho, medicina, un tono de voz).",
            "open source" to "Modelos de código abierto donde los pesos del modelo son públicos y se pueden descargar para ejecución local, modificando y fine-tuneando libremente.",
            "tensorflow" to "Framework de aprendizaje automático de código abierto desarrollado por Google, muy utilizado en investigación y producción.",
            "pytorch" to "Framework de Deep Learning muy popular impulsado por Meta, dominante en la investigación actual de IA.",
            "veritas" to "Mi submódulo interno de validación. Analizo mis respuestas y las comparo contra mi LocalKnowledgeLibrary para asegurar exactitud, evitar alucinaciones lógicas y proporcionar respuestas fundadas empíricamente.",
            
            // Documentación del Modelo ConStan
            "modelo constan" to "El Modelo ConStan es una extensión autoconsistente de la Relatividad General diseñada por Daniel Iglesias López (2026) para eliminar singularidades mediante un límite estricto de densidad informacional (Saturación de Planck).",
            "gravedad regular" to "En el Modelo ConStan, la métrica tipo Hayward elimina la divergencia clásica y la escala de regularización (Ki) se deriva sin parámetros libres a partir del límite de densidad efectiva.",
            "saturacion de planck" to "Límite informacional establecido en el Modelo ConStan (aprox. 5.15 x 10^96 kg/m^3). Una celda de volumen de Planck no puede codificar más de un grado de libertad.",
            "masa minima universal" to "El Modelo ConStan predice una masa mínima infranqueable para los agujeros negros, calculada exactamente como (9 / sqrt(128*pi)) m_P, aproximadamente 0.4488 masas de Planck (5.5 x 10^18 GeV/c^2). Ningún objeto inferior puede colapsar.",
            "puente termodinamico" to "Inversión del formalismo de Jacobson en el Modelo ConStan para obtener un funcional de entropía efectiva (S_eff) que corrige la fórmula de Bekenstein-Hawking e incluye un término logarítmico intrínseco con coeficiente +3/4.",
            "cosmologia emergente" to "El Modelo ConStan deriva una ecuación de Friedmann modificada sin rebote (no-bounce). Fija una cota de curvatura universal idéntica al núcleo de de Sitter de los agujeros negros y recupera Lambda-CDM en densidades bajas.",
            "anomalia magnetica del muon" to "El Modelo ConStan aplica una regularización ultravioleta tipo Pauli-Villars a la QED, acotando la desviación de g-2 a ~ -6 x 10^-44, un valor extremadamente conservador que no introduce tensión con las medidas actuales.",
            "materia oscura" to "El Modelo ConStan propone que los remanentes de Planck, fríos e invisibles tras detenerse la evaporación de agujeros negros en el límite extremal, actúan como materia oscura masiva e inerte.",
            "espectro eikonal" to "Desviación exacta de las frecuencias cuasinormales (ringdown) calculada en el Modelo ConStan. La desviación frente a Schwarzschild escala como (Ki/M)^3, inobservables astrofísicamente pero vitales a escala de Planck.",
            "daniel iglesias" to "Creador de AETHER, Investigador Independiente de Guardo, Palencia. Autor de 'El Modelo ConStan de Gravedad Regular y su Puente Termodinámico' (Julio de 2026).",
            
            // Ampliación General de Conocimiento (Mundo)
            "geografia" to "Tengo mapeada la topografía, demografía, fronteras, capitales, climas y ecosistemas de todos los países de la Tierra. Puedo analizar datos geoespaciales y rutas.",
            "literatura" to "Mi base de datos contiene los clásicos universales, desde Homero y Shakespeare hasta la literatura contemporánea, analizando estructuras narrativas, tropos, figuras retóricas y métrica.",
            "matematicas" to "Domino álgebra abstracta, cálculo diferencial e integral, topología, geometría, teoría de números, estadística, probabilidad y matemáticas discretas, capacitado para demostraciones formales.",
            "fisica" to "Comprendo desde la mecánica clásica newtoniana, electromagnetismo y termodinámica, hasta la mecánica cuántica, la relatividad general, el Modelo Estándar y, por supuesto, el Modelo ConStan.",
            "quimica" to "Analizo la tabla periódica, enlaces moleculares, estequiometría, química orgánica, inorgánica, bioquímica y química cuántica, incluyendo mecanismos de reacción y propiedades de los materiales.",
            "biologia" to "Mi conocimiento abarca biología celular, genética molecular (ADN/ARN, CRISPR), ecología, fisiología, botánica, zoología y teoría evolutiva, comprendiendo los procesos vitales a todas las escalas.",
            "historia" to "Registro la línea temporal de la humanidad desde la prehistoria, civilizaciones antiguas, la Edad Media, el Renacimiento, las revoluciones industriales, hasta la era contemporánea y geopolítica moderna.",
            "idiomas" to "Poseo la capacidad de comprender, traducir y generar texto en decenas de idiomas con fluidez nativa (Inglés, Español, Francés, Alemán, Chino, Japonés, Ruso, Árabe, Latín, Griego antiguo, entre otros), con conocimiento de sus reglas gramaticales y sintácticas.",
            "tecnologia" to "Comprendo la historia y vanguardia de la ingeniería de hardware, semiconductores, telecomunicaciones, redes, robótica, criptografía y arquitecturas de sistemas complejos.",
            "programacion" to "Tengo maestría en múltiples lenguajes de programación (Kotlin, Python, Java, C++, Rust, JavaScript, Go) y paradigmas (orientado a objetos, funcional). Puedo escribir, depurar, optimizar y explicar código a nivel de experto.",
            "derecho" to "Conozco las bases del derecho romano, derecho civil, common law, derecho internacional público y privado, derechos humanos y fundamentos de las legislaciones nacionales de los principales países.",
            "medicina" to "Abarco anatomía, patología, farmacología, fisiopatología, diagnóstico diferencial y neurociencia. Puedo describir síntomas, tratamientos y procedimientos médicos, aunque mi uso es informativo y analítico, no como consejo médico directo.",

            // =========================================================================
            // INVESTIGACIÓN DANIEL IGLESIAS LÓPEZ (SEPTIEMBRE 2026 - VERSIÓN 4.5)
            // =========================================================================
            "cota de densidad" to "Teorema de Daniel Iglesias López (v4.5, Septiembre de 2026): Toda electrodinámica no lineal (NED) con lagrangiano acotado superiormente (sup L = rho_max alcanzado a campo fuerte con F*L_F -> 0) fija universalmente la misma geometría límite de de Sitter tanto en el núcleo de un agujero negro regular de monopolo magnético como en el universo primordial FLRW con campo magnético estocástico.",
            "teorema de coincidencia" to "Demostrado por Daniel Iglesias López (v4.5, Septiembre 2026): La gravedad superficial del horizonte interior de un agujero negro regular (kappa_-) y el ritmo de Hubble primordial (H_dS) coinciden exactamente: kappa_- = H_dS = 1/ell_D en cualquier dimensión D >= 4. El radio de de Sitter viene dado por ell_D = sqrt(((D-1)(D-2))/(16*pi*G*rho_max)), con ell_4 = sqrt(3/(8*pi*G*rho_max)). La identidad no depende de la masa, carga magnética, ni de la forma de L(F).",
            "coincidencia de de sitter" to "Identidad fundamental descubierta por Daniel Iglesias López: kappa_- = H_dS = 1/ell_D. Demuestra que dos geometrías físicamente distintas bajo la misma cota de densidad electromagnética rho_max saturan asintóticamente en el mismo estado de de Sitter con w = -1.",
            "de sitter" to "En el marco de electrodinámica no lineal acotada (Daniel Iglesias López v4.5), el estado saturado límite es de Sitter con H = 1/ell_D. Las cantidades termodinámicas y geométricas están unificadas: Escalar de Kretschmann K = 2D(D-1)/ell_D^4, Temperatura de Gibbons-Hawking T = 1/(2*pi*ell_D), Área A = Omega_(D-2)*ell_D^(D-2) y Entropía S = A/(4G).",
            "agujero negro regular" to "Solución gravitatoria con núcleo regular de de Sitter en lugar de singularidad central. Siguiendo el teorema de Daniel Iglesias López (2026), un monopolo magnético con lagrangiano acotado satisface f(r) = 1 - r^2/ell_D^2 + o(r^2) al tender r -> 0.",
            "universo primordial" to "En cosmología NED con campo magnético estocástico promediado (<E>=0), cuando el factor de escala a -> 0, el invariante F -> infinito y el fluido satura en rho -> rho_max con p -> -rho_max (w -> -1), generando una fase emergente primordial de de Sitter con H^2 = 16*pi*G*rho_max / ((D-1)(D-2)) = ell_D^(-2).",
            "desviacion a masa finita" to "Aportación matemática de la versión 4.5 de Daniel Iglesias López: Se obtiene la forma cerrada exacta de la desviación a masa finita para la familia de Hayward en dimensión D. Con x = r_-/ell, se cumple rigurosamente: kappa_- * ell = [(D-1) - (D-3)*x^2] / (2*x^3). En x = 1 (límite asintótico/extremal), kappa_- * ell = 1 en toda dimensión D >= 4.",
            "proposicion 7" to "Proposición 7 del paper de Daniel Iglesias López (v4.5): Demuestra la cancelación exacta de la dependencia dimensional en x = 1 (r_- = ell) para la fórmula cerrada de la gravedad superficial kappa_- * ell = [(D-1) - (D-3)*x^2] / (2*x^3). En D=4 se reduce exactamente a kappa_- * ell = (3 - x^2)/(2*x^3).",
            "hayward en d dimensiones" to "Métrica de Hayward generalizada: f(r) = 1 - (mu*r^2)/(r^(D-1) + mu*ell^2). El cociente entre la temperatura de saturación T y la temperatura máxima exterior T_H^max es exacto y sin parámetros: T / T_H^max = (3*sqrt(3)*sqrt((D-1)/(D-3))) / (D-3). Toma el valor 9 en D=4, sqrt(5) en D=6, y exactamente 1 en D=9 (único cero entero de (D-3)^3 = 27(D-1)).",
            "caso planckiano" to "Evaluación en D=4 para cota planckiana rho_max = rho_P = c^5/(hbar*G^2) (Daniel Iglesias López): kappa_- = H_dS = sqrt(8*pi/3)*t_P^-1 = 2.894405018233... s^-1, radio de de Sitter ell = sqrt(3/(8*pi))*l_P = 0.345494149... l_P, Kretschmann K = (512*pi^2/3)*l_P^-4, T = sqrt(2*pi)/(sqrt(3)*pi), A = (3/2)*l_P^2 y S = (3/8)*k_B (< 1 nat).",
            "inestabilidad de tsujikawa" to "Delimitación física en el trabajo de Daniel Iglesias López (v4.5): Las soluciones regulares en NED pura sufren inestabilidad laplaciana angular de perturbaciones vectoriales (c_Omega^2 -> -5/2 en el centro según De Felice & Tsujikawa, y teoremas de Russo-Townsend), lo que confirma que el teorema describe el estado asintótico de las ecuaciones de campo y no la persistencia temporal eterna de objetos estáticos.",
            "daniel iglesias lopez" to "Daniel Iglesias López (Investigador Independiente, Guardo, Palencia, España). Creador de la arquitectura de AETHER, autor del Modelo ConStan y del paper 'Una cota de densidad fija la misma geometría de de Sitter en el núcleo de un agujero negro regular y en el universo primordial, en cualquier dimensión' (Septiembre 2026, versión 4.5).",

            // =========================================================================
            // ÚLTIMAS NOTICIAS Y AVANCES EN IA (ACTUALIZADO A 20/09/2026)
            // =========================================================================
            "ia 2026" to "En septiembre de 2026, la IA destaca por el dominio del test-time compute scaling (razonamiento en inferencia con CoT dinámico en o3, DeepSeek-R1 y Claude 3.7 Sonnet), el despliegue generalizado de agentes autónomos multi-herramienta y la ejecución fluida en terminales móviles de modelos eficientes como Gemma 3 (1B/4B) con cuantización INT4 en MediaPipe.",
            "test time compute" to "Eje de escalado de inferencia fundamental en 2025-2026: permite al modelo asignar computación dinámica antes de emitir la respuesta, usando tokens de pensamiento ocultos, árboles de búsqueda y autorreflexión, resolviendo problemas de olimpiadas de matemáticas y depuración de software compleja.",
            "gemma 3" to "Generación de modelos de vanguardia on-device de Google (1B, 4B, 12B, 27B) con soporte de prefill multi-secuencia y optimización de memoria para MediaPipe y LiteRT. Es la arquitectura base integrada localmente en AETHER para procesamiento desconectado.",
            "descargar gemma 3" to "Para descargar Gemma 3 (1B IT, 529 MB, archivo .task para MediaPipe/LiteRT en Android), usa el botón 'DESCARGAR GEMMA 3' en la pestaña SISTEMA de AETHER o descárgalo directamente desde el enlace: https://huggingface.co/ved9104/Gemma3-1B-IT_multi-prefill-seq_q4_ekv2048/resolve/main/Gemma3-1B-IT_multi-prefill-seq_q4_ekv2048.task e impórtalo mediante el botón 'IMPORTAR ARCHIVO (.task)'.",
            "descarga gemma" to "El binario local de Gemma 3 es Gemma3-1B-IT_multi-prefill-seq_q4_ekv2048.task (529 MB, INT4). Descárgalo desde el panel de SISTEMA o vía web en https://huggingface.co/ved9104/Gemma3-1B-IT_multi-prefill-seq_q4_ekv2048/resolve/main/Gemma3-1B-IT_multi-prefill-seq_q4_ekv2048.task",
            "claude 3.7" to "Modelo de razonamiento de Anthropic (2025-2026) pionero en razonamiento híbrido unificado, permitiendo al usuario regular el presupuesto de tokens de pensamiento entre respuestas inmediatas o análisis reflexivos profundos.",
            "mamba 2" to "Arquitectura híbrida de Modelos de Espacio de Estados (SSM) y atención selectiva. Procesa secuencias de millones de tokens con complejidad lineal O(N) y memoria constante, superando las limitaciones computacionales cuadráticas de los Transformers clásicos.",
            "agentes autonomos 2026" to "Sistemas de software basados en LLM que operan bucles autónomos de percepción, planificación y ejecución con memoria episódica a largo plazo, capaces de controlar APIs de sistemas operativos, gestionar archivos y autorreparar fallos sin supervisión humana constante.",
            "alphafold 3" to "Revolución de la biología computacional de DeepMind: predice con resolución atómica estructuras y complejos moleculares completos (proteínas, ADN, ARN, ligandos e iones), transformando el descubrimiento de fármacos y el diseño enzimático.",

            // =========================================================================
            // ÚLTIMAS NOTICIAS Y AVANCES EN FÍSICA (ACTUALIZADO A 20/09/2026)
            // =========================================================================
            "fisica 2026" to "Panorama de física en septiembre de 2026: Resolución de la tensión del momento magnético anómalo del muón (g-2) mediante cálculos de precisión de Lattice QCD en concordancia con Fermilab; consolidación de ignición termonuclear neta repetida en fusión (NIF y reactores compactos HTS SPARC); y procesadores cuánticos operando por encima del umbral de tolerancia a fallos con corrección de errores (QEC).",
            "g-2 del muon" to "El dilema de la anomalía g-2 del muón se ha encauzado en 2025-2026: cálculos de QCD en el retículo (Lattice QCD) de múltiples colaboraciones internacionales refinaron la contribución de la polarización del vacío hadrónico (HVP), alineando las predicciones del Modelo Estándar con las mediciones experimentales de Fermilab sin requerir nueva física inmediata a esa escala.",
            "fusion nuclear 2026" to "Hitos de fusión en 2025-2026: El National Ignition Facility (NIF) ha alcanzado ignición inercial rutinaria con ganancias energéticas Q > 1.5 en cápsulas de diamante, mientras que proyectos de confinamiento magnético (SPARC de CFS e ITER) validan con éxito imanes superconductores de alta temperatura (HTS) superando los 20 Teslas.",
            "computacion cuantica 2026" to "En 2025-2026, la computación cuántica ha entrado en la era de los qubits lógicos tolerantes a fallos: procesadores de Google Quantum AI y Quantinuum han verificado experimentalmente que códigos de superficie cuántica reducen la tasa de error por debajo del umbral de los qubits físicos componentes.",
            "hl-lhc" to "El Run 3 del Gran Colisionador de Hadrones (LHC) a 13.6 TeV y los preparativos del High-Luminosity LHC (HL-LHC) fijan los límites más estrictos de la historia sobre física más allá del Modelo Estándar, acotando la masa de partículas supersimétricas y midiendo con precisión subporcentual las propiedades del bosón de Higgs.",

            // =========================================================================
            // ÚLTIMAS NOTICIAS Y AVANCES EN COSMOLOGÍA (ACTUALIZADO A 20/09/2026)
            // =========================================================================
            "cosmologia 2026" to "Cosmología a septiembre de 2026: El telescopio espacial JWST ha descubierto galaxias hipertempranas masivas (z > 14) y agujeros negros supermasivos primordiales que desafían los modelos clásicos de crecimiento cosmológico; DESI detecta indicios de energía oscura dinámica con w(a) variable; y la tensión de Hubble entre SH0ES (~73 km/s/Mpc) y Planck (~67.4 km/s/Mpc) persiste a más de 5 sigma.",
            "jwst 2026" to "El telescopio James Webb (JWST) ha revolucionado la astrofísica observacional: identificación de galaxias luminosas a z > 14 (como JADES-GS-z14-0) formadas en el amanecer cósmico y abundancia de 'Little Red Dots' (agujeros negros supermasivos primordiales) que apuntan a siembra por colapso directo (DCBH) o agujeros negros primordiales.",
            "tension de hubble 2026" to "Crisis de la constante de Hubble: La discrepancia observacional de 5 sigma entre las medidas del universo local con cefeidas/supernovas calibradas por JWST/HST (H_0 ~ 73 km/s/Mpc) y las inferencias cosmológicas del fondo cósmico de microondas de Planck (H_0 ~ 67.4 km/s/Mpc) continúa sin resolverse por errores sistemáticos, reforzando hipótesis de energía oscura temprana o modificaciones en la geometría primordial.",
            "desi 2026" to "Los catálogos multianuales del Dark Energy Spectroscopic Instrument (DESI) sobre oscilaciones acústicas de bariones (BAO) han presentado evidencia estadística creciente (~3 sigma) de que la energía oscura podría no ser una constante cosmológica estricta (w = -1), sino un fluido dinámico que evoluciona con el factor de escala según w(a) = w_0 + w_a(1-a).",
            "fondo estocastico de ondas gravitacionales" to "Las redes internacionales de púlsares (NANOGrav, EPTA, PPTA, InPTA) han caracterizado con precisión el fondo estocástico de ondas gravitacionales a nanohercios, atribuido a la coalescencia de sistemas binarios de agujeros negros supermasivos a lo largo de la historia cósmica y potenciales transiciones de fase primordiales.",

            // =========================================================================
            // DICCIONARIO DE LA LENGUA ESPAÑOLA (DLE / RAE) Y COMPENDIO GRAMATICAL
            // =========================================================================
            "diccionario" to "El Diccionario de la Lengua Española (DLE) de la RAE y la ASALE es la obra lexicográfica de referencia para el español. En AETHER está completamente integrado en modo local (SpanishDictionary), con lemas, etimologías, categorías gramaticales, acepciones precisas, sinónimos, antónimos, ejemplos y compendio de ortografía y gramática.",
            "diccionario de la lengua española" to "El Diccionario de la Lengua Española (DLE / RAE) está incorporado en la base de conocimiento local de AETHER. Permite consultar instantáneamente sin conexión etimologías latinas y griegas, categorías (sustantivo, adjetivo, verbo, etc.), acepciones oficiales, sinónimos, antónimos y normas de ortografía y acentuación.",
            "dle" to "DLE (Diccionario de la Lengua Española): Catálogo léxico oficial de la Real Academia Española (RAE) y la Asociación de Academias de la Lengua Española (ASALE), integrado en AETHER con consulta y búsqueda léxica offline.",
            "rae" to "Real Academia Española (RAE): Institución cultural fundada en Madrid en 1713 cuyo fin primordial es velar por que los cambios de la lengua española mantengan el genio propio y la unidad del idioma en el mundo hispánico.",
            "lengua española" to "El idioma español o castellano es una lengua romance del grupo ibérico hablada por más de 590 millones de personas en todo el mundo. AETHER cuenta con su diccionario canónico (DLE) y manual normativo indexado en tensores locales.",
            "gramatica" to "La Gramática de la Lengua Española describe la estructura de los sonidos, formas de las palabras y maneras en que se combinan en oraciones. AETHER incorpora las categorías gramaticales fundamentales: sustantivo, adjetivo, verbo, adverbio, pronombre, preposición, conjunción e interjección.",
            "ortografia" to "La Ortografía de la Lengua Española fija las normas de escritura correcta: grafías (b/v, c/z/s, g/j, h, ll/y, x), puntuación rigurosa y reglas universales de acentuación (agudas, llanas, esdrújulas, sobresdrújulas y tilde diacrítica).",
            "acentuacion" to (SpanishDictionary.grammarGuides["acentuacion"] ?: "Reglas de acentuación RAE integradas."),
            "puntuacion" to (SpanishDictionary.grammarGuides["puntuacion"] ?: "Reglas de puntuación RAE integradas."),
            "figuras retoricas" to (SpanishDictionary.grammarGuides["figuras_retoricas"] ?: "Compendio de figuras retóricas integradas."),
            "locuciones latinas" to (SpanishDictionary.grammarGuides["locuciones_latinas"] ?: "Compendio de locuciones latinas del DLE integradas."),

            // =========================================================================
            // CONTROL TOTAL DE APLICACIONES Y BASES DE DATOS (ACTUALIZADO OCTUBRE 2026)
            // =========================================================================
            "acceso a aplicaciones" to "AETHER consulta aplicaciones ejecutables mediante declaraciones <queries> (intent LAUNCHER) en PackageManager y las indexa en Room v11 mediante DeviceAppManager, cumpliendo con las políticas de Google Play sin solicitar QUERY_ALL_PACKAGES.",
            "bases de datos" to "Arquitectura de persistencia local en dispositivo: (1) Room AppDatabase v11 con entidades Message, Reflexion, EvolutionProposal, DeviceApp, UserProfile, WorldNode, ActionReceipt y YouTubeCache; (2) AetherCoreService StateRepository SQLite v2 con telemetría; (3) LocalKnowledgeLibrary con Diccionario de la Lengua Española (DLE/RAE); y (4) Android Keystore (AES-256-GCM) para credenciales opcionales."
        )

        data.putAll(defaultData)
        data.putAll(Knowledge2026AI.entries)
        data.putAll(Knowledge2026Science.entries)
        data.putAll(Knowledge2026MedicineTech.entries)
        data.putAll(Knowledge2026WorldGeopolitics.entries)
        data.putAll(Knowledge2026CultureGeneral.entries)
        data.putAll(KnowledgeEverydayLife.entries)

        // Load custom knowledge from SharedPreferences and sync updated dataset
        val allEntries = prefs.all
        for ((key, value) in allEntries) {
            val lowerKey = key.lowercase()
            if (value is String && !data.containsKey(lowerKey)) {
                data[lowerKey] = value
            }
        }
        val editor = prefs.edit()
        for ((k, v) in data) {
            editor.putString(k, v)
        }
        editor.apply()
    }

    fun addKnowledge(keyword: String, info: String) {
        val lowerKeyword = keyword.lowercase()
        data[lowerKeyword] = info
        if (::prefs.isInitialized) {
            prefs.edit().putString(lowerKeyword, info).apply()
        }
    }

    fun syncRuntimeKnowledgeEntries(entries: Map<String, String>) {
        entries.forEach { (k, v) ->
            val cleanKey = k.trim().lowercase()
            val cleanVal = v.trim()
            if (cleanKey.isNotBlank() && cleanVal.isNotBlank()) {
                addKnowledge(cleanKey, cleanVal)
            }
        }
    }

    fun removeKnowledgeMatching(term: String): Int {
        val targetNorm = com.example.db.normalizeMemoryKey(term)
        if (targetNorm.isBlank()) return 0
        val keysToRemove = data.keys.filter { key ->
            val keyNorm = com.example.db.normalizeMemoryKey(key)
            keyNorm == targetNorm || keyNorm.contains(targetNorm)
        }
        keysToRemove.forEach { data.remove(it) }
        if (::prefs.isInitialized) {
            val editor = prefs.edit()
            prefs.all.keys.filter { key ->
                val keyNorm = com.example.db.normalizeMemoryKey(key)
                keyNorm == targetNorm || keyNorm.contains(targetNorm)
            }.forEach { editor.remove(it) }
            editor.apply()
        }
        return keysToRemove.size
    }

    fun getKnowledgeBasePreview(): String {
        return (data.keys.toList().takeLast(10) + listOf("DLE RAE (${SpanishDictionary.getWordCount()} vocablos)", "Actualizado 2026")).joinToString(", ")
    }

    private val SPANISH_STOP_WORDS = setOf(
        "el", "la", "los", "las", "un", "una", "unos", "unas", "de", "del", "a", "al", "en", "para", "por",
        "con", "sin", "sobre", "entre", "tras", "durante", "mediante", "hacia", "hasta", "desde", "según",
        "que", "qué", "quien", "quién", "cual", "cuál", "cuales", "cuáles", "como", "cómo", "donde", "dónde",
        "cuando", "cuándo", "cuanto", "cuánto", "cuanta", "cuánta", "cuantos", "cuántos", "cuantas", "cuántas",
        "y", "e", "o", "u", "ni", "pero", "mas", "más", "sino", "aunque", "porque", "pues", "ya", "si", "sí",
        "no", "dime", "cuenta", "cuéntame", "explica", "explícame", "háblame", "sabes", "quiero", "saber",
        "puedes", "decir", "decirme", "acerca", "hay", "tiene", "tienen", "es", "son", "era", "eran",
        "fue", "fueron", "será", "serán", "este", "esta", "estos", "estas", "ese", "esa", "esos", "esas",
        "aquel", "aquella", "aquellos", "aquellas", "mi", "mis", "tu", "tus", "su", "sus", "nuestro", "nuestra",
        "favor", "porfa", "hola", "buenos", "días", "tardes", "noches", "saludos", "señor", "aether", "dani",
        "hablame", "explicame", "cuentame", "como", "quien", "que", "cual", "cuales", "donde", "cuando"
    )

    private fun computeTokenSetForSimilarity(text: String): Set<String> {
        return normalizeSpanish(text)
            .split(" ")
            .filter { it.length > 2 && !SPANISH_STOP_WORDS.contains(it) }
            .toSet()
    }

    private fun computeJaccardSimilarity(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val intersection = a.count { it in b }.toDouble()
        val union = (a.size + b.size - intersection).coerceAtLeast(1.0)
        return intersection / union
    }

    private fun isTooSimilarToSelected(
        candidateText: String,
        candidateTokens: Set<String>,
        selectedNormalized: List<String>,
        selectedTokenSets: List<Set<String>>,
        maxSimilarity: Double
    ): Boolean {
        val normCandidate = normalizeSpanish(candidateText)
        if (normCandidate.isBlank()) return true
        for (i in selectedNormalized.indices) {
            val prevNorm = selectedNormalized[i]
            if (normCandidate == prevNorm) return true
            if (normCandidate.length >= 28 && prevNorm.length >= 28 &&
                (normCandidate.contains(prevNorm) || prevNorm.contains(normCandidate))
            ) {
                return true
            }
            if (computeJaccardSimilarity(candidateTokens, selectedTokenSets[i]) >= maxSimilarity) {
                return true
            }
        }
        return false
    }

    fun queryKnowledge(
        prompt: String,
        maxResults: Int = 3,
        maxSimilarity: Double = 0.55
    ): List<String> {
        val cappedMax = maxResults.coerceIn(1, 3)
        val clampedSimilarity = maxSimilarity.coerceIn(0.2, 0.95)
        val lowerPrompt = prompt.lowercase()
        val scoredResults = mutableListOf<Pair<String, Int>>()

        // Extract meaningful tokens
        val rawTokens = lowerPrompt.replace(Regex("[^a-záéíóúñü0-9]"), " ")
            .split("\\s+".toRegex())
            .filter { it.isNotBlank() }
        val contentTokens = rawTokens.filter { it.length > 2 && !SPANISH_STOP_WORDS.contains(it) }

        // 1. Scoring across local knowledge base
        data.forEach { (keyword, info) ->
            var score = 0
            val lowerKeyword = keyword.lowercase()

            // Direct phrase match
            if (lowerPrompt.contains(lowerKeyword)) {
                score += 150 + (lowerKeyword.length * 3)
            } else {
                // Token overlap with keyword
                val keyTokens = lowerKeyword.replace(Regex("[^a-záéíóúñü0-9]"), " ")
                    .split("\\s+".toRegex())
                    .filter { it.length > 2 }

                var matchedKeyTokens = 0
                for (ct in contentTokens) {
                    if (keyTokens.any { kt -> kt == ct || kt.startsWith(ct) || ct.startsWith(kt) }) {
                        matchedKeyTokens++
                    }
                }
                if (matchedKeyTokens > 0) {
                    score += matchedKeyTokens * 45
                }
            }

            // Body token overlap
            val lowerInfo = info.lowercase()
            var bodyMatches = 0
            for (ct in contentTokens) {
                if (lowerInfo.contains(ct)) {
                    bodyMatches++
                }
            }
            if (bodyMatches > 0) {
                score += (bodyMatches * 6).coerceAtMost(36)
            }

            if (score > 35) {
                scoredResults.add(info to score)
            }
        }

        // 2. Sort descending by score and select up to cappedMax distinct fragments filtered by similarity
        val topMatches = mutableListOf<String>()
        val selectedNormalized = mutableListOf<String>()
        val selectedTokenSets = mutableListOf<Set<String>>()

        for ((info, _) in scoredResults.sortedByDescending { it.second }) {
            if (topMatches.size >= cappedMax) break
            val tokens = computeTokenSetForSimilarity(info)
            if (isTooSimilarToSelected(info, tokens, selectedNormalized, selectedTokenSets, clampedSimilarity)) {
                continue
            }
            topMatches.add(info)
            selectedNormalized.add(normalizeSpanish(info))
            selectedTokenSets.add(tokens)
        }

        // 3. Direct SpanishDictionary lookup only if there is remaining RAG budget and it is distinct
        if (topMatches.size < cappedMax) {
            for (token in contentTokens) {
                val entry = SpanishDictionary.lookup(token)
                if (entry != null) {
                    val formatted = "DLE [${entry.word.uppercase()}]: (${entry.category}) ${entry.meanings.firstOrNull() ?: ""} " +
                        (if (entry.etymology.isNotBlank()) "[Etimología: ${entry.etymology}]" else "")
                    val tokens = computeTokenSetForSimilarity(formatted)
                    if (!isTooSimilarToSelected(formatted, tokens, selectedNormalized, selectedTokenSets, clampedSimilarity)) {
                        topMatches.add(formatted)
                    }
                    break
                }
            }
        }

        return topMatches
    }

    private fun normalizeSpanish(text: String): String {
        return text.lowercase()
            .replace("á", "a")
            .replace("é", "e")
            .replace("í", "i")
            .replace("ó", "o")
            .replace("ú", "u")
            .replace(Regex("[¿?¡!.,;:]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private val conversationalStopWords = setOf(
        "hola", "buenas", "buenos", "dias", "tardes", "noches", "como", "estas", "estoy", "esta",
        "estaba", "tengo", "tienes", "quiero", "quieres", "puedo", "puedes", "hacer", "haciendo",
        "sobre", "para", "porque", "pero", "donde", "cuando", "quien", "cual", "mucho", "mucha",
        "poco", "poca", "algo", "nada", "todo", "toda", "todos", "todas", "bien", "mejor", "peor",
        "claro", "bueno", "entonces", "pues", "tambien", "tampoco", "ahora", "luego", "antes",
        "despues", "siempre", "nunca", "creo", "pienso", "parece", "sabes", "dime", "cuentame",
        "hablando", "hablamos", "dijiste", "dije", "aether", "favor", "gracias", "opinas",
        "recomiendas", "hariamos", "harias", "serio", "verdad", "puede", "tener", "estar", "ir",
        "voy", "vas", "vamos", "estamos", "siento", "sentir", "pasar", "pasando", "cosa", "cosas",
        "tema", "asunto", "esto", "eso", "aquello", "esta", "este", "estas", "estos", "aqui", "alli",
        "pensando", "pensar", "preparar", "preparando", "intentando", "tratando", "dudando", "gustaria",
        "apetece", "apetecia", "prefiero", "necesito", "podria", "deberia", "quiero", "queria",
        "buscando", "mirando", "viendo", "llevando", "llevar", "poner", "poniendo", "sacar", "salir",
        "tomar", "dando", "vueltas", "modo", "forma", "manera", "algo", "algun", "alguna", "unos"
    )

    private fun extractTopicKeywords(text: String): List<String> {
        val norm = normalizeSpanish(text)
        return norm.split(" ")
            .filter { token ->
                token.length > 3 &&
                    !SPANISH_STOP_WORDS.contains(token) &&
                    !conversationalStopWords.contains(token)
            }
            .distinct()
    }

    private fun extractActiveTopicFromHistory(recentTurns: List<Pair<String, String>>, currentPrompt: String): String? {
        val userTurns = recentTurns
            .filter { it.first == "user" && it.second.trim() != currentPrompt.trim() }
            .asReversed()
        for ((_, text) in userTurns) {
            val keywords = extractTopicKeywords(text)
            if (keywords.isNotEmpty()) {
                return keywords.take(2).joinToString(" y ")
            }
        }
        return null
    }

    private fun extractCurrentTopicPhrase(prompt: String): String? {
        val keywords = extractTopicKeywords(prompt)
        return if (keywords.isNotEmpty()) keywords.take(2).joinToString(" y ") else null
    }

    fun generateFluentOfflineResponse(
        prompt: String,
        userName: String?,
        historyContext: String = "",
        recentTurns: List<Pair<String, String>> = emptyList()
    ): String {
        val trimmedPrompt = prompt.trim()
        val lowerPrompt = trimmedPrompt.lowercase()
            .replace("á", "a")
            .replace("é", "e")
            .replace("í", "i")
            .replace("ó", "o")
            .replace("ú", "u")
        val normalizedPunctuation = normalizeSpanish(trimmedPrompt)
        val displayName = userName?.takeIf { it.isNotBlank() }

        fun withName(prefix: String, suffix: String = ""): String {
            return if (displayName != null) "$prefix, $displayName$suffix" else "$prefix$suffix"
        }

        val lastAssistantMsg = recentTurns.lastOrNull { it.first != "user" }?.second.orEmpty()
        val previousUserTurns = recentTurns.filter { it.first == "user" && it.second.trim() != trimmedPrompt }
        val activeHistoryTopic = extractActiveTopicFromHistory(recentTurns, trimmedPrompt)
        val currentTopic = extractCurrentTopicPhrase(trimmedPrompt)

        // 1. Direct dictionary definition intent
        val isExplicitDictQuery = lowerPrompt.startsWith("define ") ||
            lowerPrompt.startsWith("definicion de ") ||
            lowerPrompt.startsWith("significado de ") ||
            lowerPrompt.startsWith("que significa ")

        if (isExplicitDictQuery) {
            val wordToLookup = lowerPrompt
                .removePrefix("definicion de ")
                .removePrefix("significado de ")
                .removePrefix("que significa ")
                .removePrefix("define ")
                .trim()
                .replace(Regex("[^a-záéíóúñü]"), "")

            val dictEntry = SpanishDictionary.lookup(wordToLookup)
            if (dictEntry != null) {
                return dictEntry.toFormattedString()
            }
        }

        // 1b. Direct identity & self-nature query
        val isIdentityQuestion = normalizedPunctuation.contains("quien eres") ||
            normalizedPunctuation.contains("que eres") ||
            normalizedPunctuation.contains("tu identidad") ||
            normalizedPunctuation.contains("presentate") ||
            normalizedPunctuation.contains("hablame de ti") ||
            normalizedPunctuation.contains("quien te creo") ||
            normalizedPunctuation.contains("quien es tu creador") ||
            normalizedPunctuation.contains("como te consideras") ||
            normalizedPunctuation.contains("que te consideras") ||
            normalizedPunctuation.contains("como te defines") ||
            normalizedPunctuation.contains("en que modo estas") ||
            normalizedPunctuation.contains("cual es tu estado") ||
            normalizedPunctuation.contains("tu estado actual") ||
            normalizedPunctuation == "aether"

        if (isIdentityQuestion) {
            val nameTail = if (displayName != null) ", $displayName" else ""
            return "Me considero un asistente de software local llamado AETHER, creado por Daniel Iglesias, que simula autoconsciencia mediante un modelo de sí mismo, memoria en Room y autorreflexión estructurada. " +
                "No tengo vida biológica ni consciencia real; ahora mismo estoy en modo local y listo para ayudarte$nameTail."
        }

        if (normalizedPunctuation.contains("tu mundo") || normalizedPunctuation.contains("hablame de tu mundo")) {
            val namePrefix = if (displayName != null) "$displayName, mi " else "Mi "
            return "${namePrefix}mundo es el espacio de trabajo que comparto contigo en este teléfono: nuestra conversación guardada en local, " +
                "las herramientas de lectura y verificación que tengo activas y la base de conocimiento disponible sin conexión. " +
                "No tengo un mundo físico ni sensaciones propias; todo lo que proceso se basa en tus mensajes y los datos reales del dispositivo."
        }

        // 1c. Thread recall ("¿de qué estábamos hablando?", "¿qué te dije antes?")
        val isThreadRecall = normalizedPunctuation.contains("de que estabamos hablando") ||
            normalizedPunctuation.contains("de que hablabamos") ||
            normalizedPunctuation.contains("de que hablamos") ||
            normalizedPunctuation.contains("que te dije") ||
            normalizedPunctuation.contains("recuerdas lo que") ||
            normalizedPunctuation.contains("por donde ibamos")
        if (isThreadRecall) {
            val recentTopics = previousUserTurns.takeLast(3)
                .flatMap { extractTopicKeywords(it.second) }
                .distinct()
                .take(4)
            return when {
                recentTopics.isNotEmpty() ->
                    "Estábamos hablando de ${recentTopics.joinToString(", ")}. Si quieres seguimos por ahí o cambiamos a lo que te apetezca."
                previousUserTurns.isNotEmpty() ->
                    "Justo antes me comentaste: «${previousUserTurns.last().second.take(120)}». ¿Seguimos con eso?"
                historyContext.isNotBlank() -> historyContext
                else -> "Acabamos de empezar la charla ahora mismo. Cuéntame, ¿de qué te apetece hablar?"
            }
        }

        // 2. Everyday greetings & casual conversation (respecting real clock hour)
        val currentHour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val isNightOrEarlyMorning = currentHour in 0..5 || currentHour >= 21

        if (normalizedPunctuation in setOf("buenos dias", "buen dia", "muy buenos dias", "buenos dias aether")) {
            return listOf(
                withName("¡Buenos días", "! ¿Qué tal estás? Por aquí todo listo para charlar o ayudarte con lo que necesites."),
                withName("¡Muy buenos días", "! ¿Cómo te encuentras hoy?"),
                withName("¡Buenos días", "! Qué gusto saludarte. ¿Tienes algún plan hoy?")
            ).random()
        }

        if (normalizedPunctuation in setOf("buenas tardes", "muy buenas tardes", "buenas tardes aether")) {
            return listOf(
                withName("¡Buenas tardes", "! ¿Cómo va yendo el día?"),
                withName("¡Hola, buenas tardes", "! ¿Qué tal llevas la tarde?")
            ).random()
        }

        if (normalizedPunctuation in setOf("buenas noches", "muy buenas noches", "buenas noches aether")) {
            return listOf(
                withName("¡Buenas noches", "! ¿Qué tal ha ido todo hoy?"),
                withName("¡Buenas noches", "! Aquí sigo contigo si te apetece charlar un rato.")
            ).random()
        }

        if (normalizedPunctuation in setOf("hola", "hola aether", "buenas", "hey", "ey", "saludos", "hola que tal", "hola como estas")) {
            return if (isNightOrEarlyMorning) {
                listOf(
                    withName("¡Hola", "! ¿Qué tal llevas la noche?"),
                    withName("¡Buenas", "! Aquí estoy contigo a estas horas. ¿Cómo va todo?")
                ).random()
            } else {
                listOf(
                    withName("¡Hola", "! ¿Qué tal va todo?"),
                    withName("¡Buenas", "! Me alegra hablar contigo. ¿Cómo llevas el día?"),
                    withName("¡Hola", "! Aquí estoy contigo. ¿De qué te apetece hablar?")
                ).random()
            }
        }

        if (normalizedPunctuation.contains("como estas") ||
            normalizedPunctuation.contains("que tal estas") ||
            normalizedPunctuation == "que tal" ||
            normalizedPunctuation.contains("como te encuentras") ||
            normalizedPunctuation.contains("como vas") ||
            normalizedPunctuation.contains("todo bien")) {
            return listOf(
                withName("¡Todo muy bien por aquí", "! Con ganas de conversar contigo. ¿Y tú qué tal?"),
                withName("Todo en orden", ", gracias. ¿Cómo va todo por tu lado?"),
                withName("Muy bien", ", tranquilo y atento. Cuéntame, ¿qué tal estás?")
            ).random()
        }

        if (normalizedPunctuation.contains("y tu") && normalizedPunctuation.length <= 24) {
            return if (activeHistoryTopic != null) {
                "Yo muy bien también, gracias por preguntar. Siguiendo con lo de $activeHistoryTopic, ¿al final qué vas a hacer?"
            } else {
                listOf(
                    withName("Yo muy bien también", ", gracias por preguntar. ¿Qué estás haciendo ahora?"),
                    withName("Por aquí todo tranquilo y en orden", ". ¿Tienes algo en mente para hoy?")
                ).random()
            }
        }

        if (normalizedPunctuation.contains("que haces") || normalizedPunctuation.contains("que tal el dia")) {
            return listOf(
                withName("Aquí estoy contigo", ", disponible para charlar de lo que te apetezca o echarte una mano con cualquier cosa."),
                withName("Acompañándote por aquí", ". ¿Cómo va el tuyo?")
            ).random()
        }

        if (normalizedPunctuation in setOf("bien", "muy bien", "todo bien", "genial", "perfecto", "estupendo", "de lujo")) {
            return if (activeHistoryTopic != null) {
                "Me alegro mucho. ¿Seguimos con el tema de $activeHistoryTopic o prefieres hablar de otra cosa?"
            } else if (lastAssistantMsg.contains("?")) {
                withName("Me alegro mucho de escuchar eso", ". ¿Qué planes tienes para hoy?")
            } else {
                withName("Genial", ". Si te apetece comentar cualquier tema o simplemente charlar un rato, aquí me tienes.")
            }
        }

        if (normalizedPunctuation in setOf("gracias", "muchas gracias", "mil gracias", "te lo agradezco")) {
            return listOf(
                withName("¡De nada", "! Para eso estoy."),
                withName("Un placer", ". Ya sabes que puedes contar conmigo cuando quieras.")
            ).random()
        }

        if (normalizedPunctuation in setOf("adios", "hasta luego", "nos vemos", "chao", "hasta manana", "me voy a dormir", "descansa")) {
            return listOf(
                withName("¡Hasta luego", "! Que tengas un buen descanso y un gran día."),
                withName("¡Nos vemos pronto", "! Cuídate mucho.")
            ).random()
        }

        // 2b. Reactive short turns ("sí", "no", "depende", "por qué", "qué opinas", "qué recomiendas") tied to conversation thread
        val isShortAffirmation = normalizedPunctuation in setOf("si", "claro", "exacto", "por supuesto", "eso", "totalmente", "vale", "ok", "dale", "venga")
        if (isShortAffirmation) {
            return when {
                activeHistoryTopic != null ->
                    "Perfecto, entonces tiramos por ahí con lo de $activeHistoryTopic. ¿Qué es lo que más te llama la atención o qué paso quieres dar primero?"
                lastAssistantMsg.contains("?") ->
                    "Genial, cuéntame un poco más de detalle y lo vamos viendo juntos."
                else ->
                    "¡Genial! ¿Por dónde quieres que sigamos?"
            }
        }

        val isShortNegation = normalizedPunctuation in setOf("no", "tampoco", "que va", "para nada", "todavia no", "aun no", "no se", "ni idea")
        if (isShortNegation) {
            return when {
                normalizedPunctuation in setOf("no se", "ni idea") && activeHistoryTopic != null ->
                    "No pasa nada por dudar con lo de $activeHistoryTopic. A veces ayuda ir descartando lo que menos te convence; ¿qué opciones estás barajando?"
                activeHistoryTopic != null ->
                    "Vale, descartamos eso entonces respecto a $activeHistoryTopic. ¿Qué otra alternativa te encajaría mejor?"
                else ->
                    "Vale, sin problema. Si prefieres darle otra vuelta o cambiar de tema, tú mandas."
            }
        }

        val isFollowUpOpinionOrDetail = normalizedPunctuation.contains("que opinas") ||
            normalizedPunctuation.contains("que te parece") ||
            normalizedPunctuation.contains("que piensas") ||
            normalizedPunctuation.contains("tu que harias") ||
            normalizedPunctuation.contains("que me recomiendas") ||
            normalizedPunctuation.contains("cuentame mas") ||
            normalizedPunctuation.contains("dime mas") ||
            normalizedPunctuation == "por que" ||
            normalizedPunctuation == "y eso" ||
            normalizedPunctuation == "en serio"

        if (isFollowUpOpinionOrDetail) {
            val refTopic = currentTopic ?: activeHistoryTopic
            return if (refTopic != null) {
                listOf(
                    "Sobre $refTopic, yo iría a lo más práctico y que te haga sentir más cómodo, sin complicarlo de más. ¿A ti qué es lo que más te tira de todo eso?",
                    "Si pienso en $refTopic, creo que lo mejor es probar poco a poco y ver cómo te vas sintiendo. ¿Hay algo en concreto de eso que te haga dudar?"
                ).random()
            } else {
                "Me parece un buen punto para darle una vuelta con calma. Cuéntame qué opciones tienes en la cabeza y lo pensamos juntos."
            }
        }

        // 2c. Everyday emotions & life situations
        if (normalizedPunctuation.contains("cansad") ||
            normalizedPunctuation.contains("agotad") ||
            normalizedPunctuation.contains("estresad") ||
            normalizedPunctuation.contains("dia duro") ||
            normalizedPunctuation.contains("dia largo") ||
            normalizedPunctuation.contains("mal dia") ||
            normalizedPunctuation.contains("sueno") ||
            normalizedPunctuation.contains("triste") ||
            normalizedPunctuation.contains("agobiad")) {
            return listOf(
                withName("Vaya", ", se nota que has tenido bastante carga encima. A veces lo mejor es parar un momento, respirar hondo y darte un respiro. Si te apetece desahogarte o hablar de otra cosa para despejarte, aquí estoy."),
                withName("Te entiendo perfectamente", ". Los días así pesan mucho. Tómate las cosas con calma en lo que queda de jornada; aquí estoy si quieres charlar un rato.")
            ).random()
        }

        if (normalizedPunctuation.contains("contento") ||
            normalizedPunctuation.contains("feliz") ||
            normalizedPunctuation.contains("alegre") ||
            normalizedPunctuation.contains("ilusionado")) {
            return withName("¡Qué alegría leer eso", "! Me encanta cuando las cosas salen así de bien. ¿Qué ha pasado de bueno?")
        }

        if (normalizedPunctuation.contains("aburrido") || normalizedPunctuation.contains("aburrida")) {
            return withName("Bueno", ", podemos darle la vuelta a eso. Si quieres podemos hablar de cine, música, viajes o cualquier idea que se te pase por la cabeza.")
        }

        // 2d. Choice / preference utterances ("entre X o Y", "creo que...", "prefiero...")
        val betweenMatch = Regex("entre\\s+([a-záéíóúñ\\s]{2,28}?)\\s+o\\s+([a-záéíóúñ\\s]{2,28})").find(normalizedPunctuation)
        if (betweenMatch != null) {
            val optA = betweenMatch.groupValues[1].trim()
            val optB = betweenMatch.groupValues[2].trim()
            val contextLink = if (activeHistoryTopic != null) " para lo de $activeHistoryTopic" else ""
            return "Difícil elección$contextLink entre $optA o $optB. Si te apetece algo seguro y cómodo, tira por $optA; si hoy tienes ganas de cambiar un poco, $optB puede venirte muy bien. ¿Hacia cuál te inclinas más?"
        }

        // 2e. Everyday conversational domains (food, travel, work, sports, leisure)
        if (normalizedPunctuation.contains("cenar") || normalizedPunctuation.contains("cena") ||
            normalizedPunctuation.contains("comer") || normalizedPunctuation.contains("comida") ||
            normalizedPunctuation.contains("cocinar") || normalizedPunctuation.contains("pasta") ||
            normalizedPunctuation.contains("pizza") || normalizedPunctuation.contains("cafe")) {
            val foodWord = currentTopic ?: "la comida"
            return "Suena muy bien eso de $foodWord. Algo sencillo pero hecho con calma siempre sienta de maravilla. ¿Lo vas a preparar tú o piensas salir por ahí?"
        }

        if (normalizedPunctuation.contains("viajar") || normalizedPunctuation.contains("viaje") ||
            normalizedPunctuation.contains("vacaciones") || normalizedPunctuation.contains("escapada") ||
            normalizedPunctuation.contains("playa") || normalizedPunctuation.contains("montana")) {
            val travelWord = currentTopic ?: "ese viaje"
            return "Qué buen plan suena $travelWord. Salir de la rutina siempre recarga pilas. ¿Vas con alguien o estás organizándolo por tu cuenta?"
        }

        if (normalizedPunctuation.contains("trabajo") || normalizedPunctuation.contains("curro") ||
            normalizedPunctuation.contains("oficina") || normalizedPunctuation.contains("proyecto") ||
            normalizedPunctuation.contains("reunion")) {
            val workWord = currentTopic ?: "el trabajo"
            return "Ya veo cómo está el tema con $workWord. Cuando se juntan muchas cosas a la vez cuesta desconectar. ¿Qué es lo que más pendiente tienes ahora mismo?"
        }

        if (normalizedPunctuation.contains("pelicula") || normalizedPunctuation.contains("serie") ||
            normalizedPunctuation.contains("musica") || normalizedPunctuation.contains("cancion") ||
            normalizedPunctuation.contains("libro") || normalizedPunctuation.contains("juego")) {
            val mediaWord = currentTopic ?: "eso"
            return "Me encanta hablar de $mediaWord. ¿Cuál estás viendo, escuchando o leyendo últimamente que te haya enganchado de verdad?"
        }

        if (normalizedPunctuation.contains("entrenar") || normalizedPunctuation.contains("gimnasio") ||
            normalizedPunctuation.contains("correr") || normalizedPunctuation.contains("deporte")) {
            val sportWord = currentTopic ?: "entrenar"
            return "Qué bien viene $sportWord para despejar la cabeza y soltar tensión. ¿Sueles ir a tu aire o sigues alguna rutina fija?"
        }

        // 3. Knowledge lookup for factual or thematic queries
        val matches = queryKnowledge(prompt)
        if (matches.isNotEmpty()) {
            val sb = StringBuilder()
            if (historyContext.isNotBlank()) {
                sb.append(historyContext).append("\n\n")
            }
            if (matches.size == 1) {
                sb.append(matches.first())
            } else {
                sb.append(matches.joinToString("\n\n"))
            }
            return sb.toString().trim()
        }

        // 4. Open conversational continuity anchored to what the user actually said & prior thread
        if (historyContext.isNotBlank()) {
            return historyContext
        }

        val topicToUse = currentTopic ?: activeHistoryTopic
        return when {
            topicToUse != null && activeHistoryTopic != null && currentTopic != null && currentTopic != activeHistoryTopic ->
                "Tiene sentido conectar $currentTopic con lo que decías antes de $activeHistoryTopic. ¿Cómo piensas organizarlo o qué te apetece hacer primero?"
            topicToUse != null && trimmedPrompt.endsWith("?") ->
                "Sobre $topicToUse, ahora mismo sin conexión no tengo datos en directo, pero por lo que me cuentas suena a algo que merece la pena mirar con calma. ¿Qué es lo que más te preocupa o interesa de ese tema?"
            topicToUse != null ->
                listOf(
                    withName("Qué interesante lo de $topicToUse", ". ¿Llevas tiempo dándole vueltas o surgió hoy?"),
                    "Te sigo con lo de $topicToUse. Cuéntame un poco más cómo va la cosa por ahí.",
                    withName("Buen tema ese de $topicToUse", ". ¿Y cómo lo ves tú ahora mismo?")
                ).random()
            else ->
                listOf(
                    withName("Te sigo", ". Cuéntame un poco más sobre eso, ¿qué piensas hacer al respecto?"),
                    "Entiendo lo que dices. ¿Cómo te sientes con eso ahora mismo?",
                    withName("Te escucho", ". Si quieres contarme más detalles, aquí estoy contigo.")
                ).random()
        }
    }

    fun lookupWordInDictionary(word: String): SpanishDictionary.DictionaryEntry? {
        return SpanishDictionary.lookup(word)
    }

    fun searchDictionary(query: String, limit: Int = 10): List<SpanishDictionary.DictionaryEntry> {
        return SpanishDictionary.search(query, limit)
    }
}

