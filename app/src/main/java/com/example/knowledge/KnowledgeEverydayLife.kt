package com.example.knowledge

/**
 * Base de Conocimiento Offline de Vida Cotidiana, Psicología Práctica, Productividad y Razonamiento.
 * Permite a AETHER asesorar, razonar y conversar fluidamente sobre cualquier inquietud o diálogo del día a día.
 */
object KnowledgeEverydayLife {

    val entries: Map<String, String> = mapOf(
        // Productividad y Gestión del Tiempo
        "pomodoro" to "La Técnica Pomodoro (creada por Francesco Cirillo) estructura el trabajo en bloques de 25 minutos de concentración intensa e ininterrumpida seguidos de 5 minutos de descanso breve. Tras cuatro ciclos, se toma un descanso prolongado de 15 a 30 minutos, reduciendo la fatiga mental y combatiendo la procrastinación.",

        "matriz eisenhower" to "Marco de priorización que clasifica las tareas en cuatro cuadrantes según su urgencia e importancia: (1) Urgente e Importante: Hacer de inmediato; (2) Importante pero No urgente: Planificar con fecha límite (donde reside el progreso estratégico a largo plazo); (3) Urgente pero No importante: Delegar o automatizar; (4) Ni urgente ni importante: Eliminar.",

        "time blocking" to "Técnica de organización personal que consiste en dividir la jornada en bloques temporales específicos dedicados exclusivamente a una tarea o categoría de actividades. Evita la sobrecarga del cambio constante de contexto ('context switching') y preserva la atención profunda para tareas de alto valor.",

        "deep work" to "El 'Trabajo Profundo' (concepto formulado por Cal Newport) es la habilidad de concentrarse sin distracciones en una tarea cognitivamente exigente. Es una capacidad cada vez más rara y valiosa en la economía actual, permitiendo dominar información compleja y producir trabajo de élite en menor tiempo.",

        // Bienestar, Mente y Hábitos
        "sueno y descanso" to "El sueño reparador está regulado por el ritmo circadiano y la acumulación de adenosina en el cerebro. La arquitectura del sueño se compone de ciclos de 90 a 110 minutos alternando sueño no-REM (fases ligeras y sueño profundo de ondas lentas donde se repara el tejido físico y se limpia la beta-amiloide) y sueño REM (donde se consolidan recuerdos y aprendizajes emocionales). Para optimizarlo: luz solar natural matutina, oscuridad total al dormir y evitar pantallas azules antes de acostarse.",

        "mindfulness" to "El mindfulness o atención plena es la práctica intencional de enfocar la conciencia en el momento presente sin juzgar. Se apoya en técnicas de respiración diafragmática (como la respiración cuadrada o 'box breathing' 4-4-4-4) y ha demostrado reducir los niveles basales de cortisol, activar el sistema nervioso parasimpático y fortalecer la corteza prefrontal.",

        "habitos atomicos" to "Los hábitos (según James Clear y Charles Duhigg) se consolidan mediante un bucle de cuatro etapas: Señal, Deseo, Respuesta y Recompensa. Para construir un buen hábito: hazlo obvio, hazlo atractivo, hazlo fácil y hazlo satisfactorio. Pequeñas mejoras acumulativas del 1% diario producen transformaciones exponenciales a lo largo del tiempo.",

        // Razonamiento y Pensamiento Crítico
        "sesgos cognitivos" to "Atajos mentales automáticos (heurísticas) que utiliza el cerebro para ahorrar energía pero que pueden inducir errores sistemáticos de juicio: el sesgo de confirmación (buscar solo datos que validen lo que ya creemos), el sesgo de anclaje (depender en exceso de la primera información recibida) y el sesgo de disponibilidad (sobrestimar la probabilidad de eventos fáciles de recordar).",

        "falacias logicas" to "Argumentos erróneos que parecen válidos a primera vista: ad hominem (atacar a la persona en lugar de refutar el argumento), hombre de paja (distorsionar la postura rival para que sea fácil de atacar), falso dilema (reducir un problema a dos extremos ignorando matices intermedios) y post hoc ergo propter hoc (asumir falsamente que si B sigue a A, A causó B).",

        "primeros principios" to "El razonamiento por primeros principios (desde Aristóteles hasta la ingeniería moderna) consiste en descomponer un problema complejo en sus verdades y componentes físicos fundamentales más básicos, libres de suposiciones heredadas, para construir una solución original e innovadora desde los cimientos.",

        // Técnicas de Aprendizaje
        "tecnica feynman" to "Método de aprendizaje en cuatro pasos: (1) Elige el concepto que deseas aprender; (2) Explícalo con tus propias palabras como si se lo enseñaras a un niño de diez años, sin jerga compleja; (3) Identifica las lagunas donde tu explicación titubea o recurre a términos técnicos vacíos; (4) Vuelve a los materiales fuente para comprender profundamente esos puntos y simplificar la analogía.",

        "repeticion espaciada" to "Principio mnemotécnico basado en la curva del olvido de Ebbinghaus: revisar la información en intervalos crecientes de tiempo (a los 2 días, a la semana, al mes) justo antes de que el cerebro esté a punto de olvidarla, forzando la reconsolidación de los circuitos neuronales en la memoria a largo plazo.",

        // Curiosidades Científicas Cotidianas
        "por que el cielo es azul" to "El cielo diurno es azul debido a la dispersión de Rayleigh: los gases de la atmósfera terrestre dispersan la luz solar en todas direcciones. Dado que la luz azul viaja en ondas más cortas y energéticas que los tonos rojos, se dispersa con mucha mayor intensidad por las moléculas de nitrógeno y oxígeno hacia nuestros ojos.",

        "como vuelan los aviones" to "El vuelo de un avión se sustenta en el equilibrio dinámico de cuatro fuerzas: sustentación, peso (gravedad), empuje (motores) y resistencia aerodinámica (arrastre). La sustentación de las alas combina la Tercera Ley de Newton (desviar un gran caudal de aire hacia abajo genera una fuerza reactiva igual y opuesta hacia arriba) y el Principio de Bernoulli (diferencial de presión creado por la geometría aerodinámica del perfil alar).",

        "como funciona el microondas" to "Un horno de microondas produce ondas electromagnéticas a una frecuencia de 2,45 GHz mediante un tubo de vacío llamado magnetrón. Las moléculas de agua presentes en los alimentos tienen un dipolo eléctrico permanente; las microondas las obligan a oscilar miles de millones de veces por segundo, transformando esa agitación molecular por fricción en calor térmico rápido.",

        "como funciona la cafeina" to "La cafeína ejerce su efecto estimulante actuando como antagonista competitivo de los receptores de adenosina en el cerebro. La adenosina se acumula durante la vigilia e induce somnolencia. Al unirse la cafeína a los receptores sin activarlos, impide que la adenosina transmita la señal de fatiga y promueve la liberación de dopamina y noradrenalina."
    )
}
