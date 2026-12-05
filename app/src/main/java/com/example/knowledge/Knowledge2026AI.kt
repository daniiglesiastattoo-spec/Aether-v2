package com.example.knowledge

/**
 * Base de Conocimiento Offline de IA y Computación Actualizada a 2026.
 * Incluye modelos de última generación, arquitecturas, agentes autónomos y computación móvil.
 */
object Knowledge2026AI {

    val entries: Map<String, String> = mapOf(
        "gemma 3" to "Gemma 3 es la familia de modelos abiertos de vanguardia de Google lanzada para inferencia eficiente on-device (variantes de 1B, 4B, 12B y 27B parámetros). Admite procesamiento multi-prefill seq, cuantización INT4 de ultra-baja degradación y está integrada de forma nativa en AETHER a través de MediaPipe y LiteRT para ejecución sin conexión a Internet.",
        
        "descargar gemma 3" to "Para descargar Gemma 3 (1B IT, 529 MB, archivo .task para MediaPipe/LiteRT en Android), usa el botón 'DESCARGAR GEMMA 3' en la pestaña SISTEMA de AETHER o descárgalo directamente desde: https://huggingface.co/ved9104/Gemma3-1B-IT_multi-prefill-seq_q4_ekv2048/resolve/main/Gemma3-1B-IT_multi-prefill-seq_q4_ekv2048.task e impórtalo con 'IMPORTAR ARCHIVO (.task)'.",

        "ia 2026" to "El panorama de la Inteligencia Artificial en 2026 está definido por cuatro pilares: (1) Escalado en tiempo de inferencia (test-time compute) con razonamiento adaptativo paso a paso; (2) Modelos locales compactos de alto rendimiento como Gemma 3 ejecutándose en teléfonos móviles; (3) Agentes autónomos capaces de orquestar herramientas, APIs y sistemas de archivos con memoria episódica; y (4) Consolidación de marcos regulatorios como el Reglamento de IA de la Unión Europea (EU AI Act).",

        "inteligencia artificial" to "La Inteligencia Artificial es el desarrollo de sistemas computacionales capaces de realizar tareas cognitivas complejas: inferencia deductiva, comprensión de lenguaje natural, reconocimiento de patrones perceptuales y resolución adaptativa de problemas. En AETHER, opera mediante tensores locales, matrices de pesos relacionales y validación empírica continua.",

        "claude 3.7" to "Claude 3.7 Sonnet es el modelo insignia de razonamiento híbrido de Anthropic (2025-2026). Permite unificar respuestas instantáneas con presupuestos de tokens de pensamiento dinámico ajustables, alcanzando resultados sobresalientes en programación avanzada, arquitectura de sistemas y matemáticas.",

        "openai o3" to "La serie OpenAI o3 (y o4-mini) representa la vanguardia de modelos orientados a razonamiento profundo mediante búsqueda guiada en árboles de inferencia y autorreflexión deliberada durante el test-time compute, superando el percentil 99 en olimpiadas de programación competitiva y cálculo.",

        "deepseek" to "DeepSeek (DeepSeek V3 y DeepSeek R1) revolucionó la industria de la IA al demostrar que una arquitectura de Mezcla de Expertos (MoE) con atención latente multi-cabeza (MLA) y optimización por refuerzo a gran escala permite entrenar modelos competitivos con las supercomputadoras de vanguardia a una fracción mínima del coste computacional tradicional.",

        "gemini" to "La familia de modelos Gemini de Google (Gemini 2.5 Pro y Flash) destaca por su capacidad multimodal nativa procesando texto, audio en tiempo real, código y video largo en una ventana de contexto masiva de más de 2 millones de tokens con latencias sub-segundo.",

        "llama" to "La familia LLaMA de Meta (Llama 3.3 y Llama 4) conforma el pilar de la IA de código abierto, ofreciendo pesos accesibles a la comunidad con arquitecturas densas y MoE altamente optimizadas para despliegues locales, servidores corporativos y fine-tuning especializado.",

        "qwen" to "Qwen (Qwen 2.5 y Qwen-Max) de Alibaba Cloud lidera los benchmarks globales de modelos abiertos en matemáticas, generación de código, resolución de problemas algorítmicos y capacidad multilingüe nativa.",

        "transformers" to "La arquitectura Transformer, introducida por Google en 'Attention Is All You Need' (2017), transformó el procesamiento del lenguaje y la visión al reemplazar la recurrencia secuencial por el mecanismo de autoatención (self-attention) paralelizable en tensores.",

        "mamba 2" to "Mamba-2 y las arquitecturas SSM (State Space Models) híbridas representan la alternativa moderna a los Transformers puros. Logran procesar secuencias de millones de tokens con complejidad temporal y espacial lineal O(N) en lugar de cuadrática O(N^2), ideal para procesamiento continuo y dispositivos móviles.",

        "test time compute" to "El test-time compute scaling es el nuevo paradigma de rendimiento en IA: en lugar de confiar únicamente en el tamaño del modelo y los datos de preentrenamiento, se asigna capacidad computacional dinámica durante la generación para explorar múltiples hipótesis, reflexionar y verificar la corrección antes de responder.",

        "agentes autonomos" to "Los agentes autónomos de IA son bucles de control cognitivo que perciben su entorno, formulan planes estructurados, seleccionan y ejecutan herramientas (APIs, comandos de shell, consultas a bases de datos) y evalúan sus propios resultados para completar objetivos complejos sin intervención paso a paso.",

        "rag" to "RAG (Retrieval-Augmented Generation) es la técnica de enriquecer las consultas de un modelo de lenguaje recuperando información contextual relevante de bases de datos externas o índices locales antes de generar la respuesta, minimizando alucinaciones y asegurando veracidad factual.",

        "cuantizacion" to "La cuantización es la técnica de compresión de modelos de IA que reduce la precisión numérica de los pesos (por ejemplo, de punto flotante FP16 de 16 bits a enteros INT4 o INT8). Permite ejecutar redes neuronales masivas en la memoria RAM de teléfonos y ordenadores personales con pérdidas casi imperceptibles de calidad.",

        "embeddings" to "Los embeddings son vectores densos de números reales que capturan la semántica profunda de palabras, frases o documentos en un espacio vectorial multidimensional. Dos textos con significado afín poseen vectores muy cercanos según la similitud del coseno.",

        "lora" to "LoRA (Low-Rank Adaptation) es un método de ajuste fino eficiente de parámetros (PEFT) que congela los pesos pre-entrenados del modelo e inyecta matrices de bajo rango entrenables, reduciendo la memoria de entrenamiento en más de un 80% sin degradar el rendimiento.",

        "robotica humanoide" to "En 2026, la robótica humanoide ha alcanzado despliegues comerciales piloto en fábricas y logística: robots como Tesla Optimus Gen 3, Figure 02 y Boston Dynamics Atlas totalmente eléctrico integran modelos de visión-lenguaje-acción (VLA) para manipulación diestra y navegación autónoma en entornos humanos.",

        "conduccion autonoma" to "La conducción autónoma de Nivel 4 en 2026 opera comercialmente en decenas de metrópolis globales (Waymo, flotas de robotaxis) y modelos de extremo a extremo (E2E) basados en redes neuronales profundas que sustituyen las reglas heúristicas rígidas por aprendizaje directo a partir de video.",

        "computacion neuromorfica" to "La computación neuromórfica emula la estructura biológica de redes neuronales pulsantes (Spiking Neural Networks) en silicio. Destaca por consumir órdenes de magnitud menos energía que las GPUs convencionales, abriendo el camino para la IA perceptual embebida ultra-eficiente.",

        "eu ai act" to "El Reglamento de Inteligencia Artificial de la Unión Europea (EU AI Act) entró en plena aplicación en 2026: prohíbe sistemas de riesgo inaceptable (puntuación social, identificación biométrica masiva indiscriminada), impone estrictos requisitos de transparencia para modelos de propósito general y sienta un estándar regulatorio internacional."
    )
}
