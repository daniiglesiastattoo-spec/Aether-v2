package com.example.knowledge

/**
 * Base de Conocimiento Offline de Física, Cosmología y Exploración Espacial Actualizada a 2026.
 * Incluye investigaciones de Daniel Iglesias López (Modelo ConStan v4.5), JWST, DESI y misiones espaciales.
 */
object Knowledge2026Science {

    val entries: Map<String, String> = mapOf(
        "fisica 2026" to "En 2026, los hitos clave de la física fundamental incluyen: la clarificación de la anomalía g-2 del muón mediante cálculos refinados de Lattice QCD en acuerdo con Fermilab; la consolidación de ignición termonuclear inercial repetida en el National Ignition Facility (Q > 1.5) y pruebas con imanes HTS de 20T; y el avance de procesadores cuánticos operando con códigos de corrección de errores (QEC) por encima del umbral de tolerancia a fallos.",

        "cosmologia 2026" to "El panorama cosmológico en 2026 se caracteriza por: el descubrimiento continuo con JWST de galaxias masivas hipertempranas a z > 14 y semillas primordiales de agujeros negros por colapso directo (DCBH); las mediciones multianuales de DESI sugiriendo una energía oscura dinámica con ecuación de estado w(a) variable; la persistencia de la tensión de Hubble a más de 5 sigma; y el Modelo ConStan v4.5 de Daniel Iglesias López que demuestra la coincidencia universal de de Sitter kappa_- = H_dS = 1/ell_D.",

        "modelo constan" to "El Modelo ConStan (desarrollado por Daniel Iglesias López en Guardo, Palencia) es una formulación regular de la gravedad que elimina singularidades centrales en agujeros negros y en el universo primordial mediante un límite intrínseco de saturación de densidad informacional a escala de Planck (rho_max), demostrando que la geometría asintótica satura universalmente en un estado de de Sitter puro.",

        "teorema de coincidencia" to "Descubierto y formalizado por Daniel Iglesias López (v4.5, Septiembre de 2026): En cualquier teoría de electrodinámica no lineal (NED) con lagrangiano acotado superiormente (sup L = rho_max), la gravedad superficial del horizonte interior de un agujero negro regular de Hayward (kappa_-) y el ritmo de Hubble primordial (H_dS) coinciden con exactitud matemática: kappa_- = H_dS = 1/ell_D en toda dimensión D >= 4.",

        "coincidencia de de sitter" to "Identidad fundamental descubierta por Daniel Iglesias López: kappa_- = H_dS = 1/ell_D. Demuestra que dos regímenes gravitatorios aparentemente distintos saturan asintóticamente en el mismo vacío de de Sitter con ecuación de estado w = -1 bajo la misma cota de densidad electromagnética rho_max.",

        "desviacion a masa finita" to "Fórmula cerrada deducida por Daniel Iglesias López (v4.5): Para la familia de Hayward en dimensión D, con x = r_-/ell, se cumple exactamente: kappa_- * ell = [(D-1) - (D-3)*x^2] / (2*x^3). En el límite asintótico x = 1, la dependencia dimensional se cancela exactamente y se recupera kappa_- * ell = 1 para cualquier D >= 4.",

        "jwst 2026" to "El Telescopio Espacial James Webb (JWST) ha revolucionado la astrofísica observacional al cartografiar el amanecer cósmico con galaxias ultra-luminosas a z > 14 (como JADES-GS-z14-0), analizar atmósferas de exoplanetas como K2-18b y el sistema TRAPPIST-1, y revelar una abundancia de 'Little Red Dots' que obligan a replantear la evolución de los agujeros negros supermasivos en el universo temprano.",

        "desi 2026" to "El Dark Energy Spectroscopic Instrument (DESI) ha cartografiado más de 40 millones de galaxias y cuásares. Sus análisis de oscilaciones acústicas de bariones (BAO) aportan indicios consistentes de que la energía oscura podría no ser una constante estricta de Einstein (w = -1), sino un fluido dinámico que decrece con el tiempo cósmico según la parametrización Chevallier-Polarski-Linder w(a) = w_0 + w_a(1-a).",

        "tension de hubble" to "La tensión de Hubble es la discrepancia estadísticamente significativa (> 5 sigma) entre el ritmo de expansión cósmica medido localmente mediante la escalera de distancias cósmica (cefeidas y supernovas Ia, con H_0 ~ 73 km/s/Mpc) y la inferencia teórica basada en el modelo Lambda-CDM aplicado al Fondo Cósmico de Microondas por Planck (H_0 ~ 67.4 km/s/Mpc). En 2026 persiste tras exhaustivas verificaciones con JWST.",

        "fusion nuclear" to "La fusión nuclear es la reacción estelar donde dos núcleos ligeros (como deuterio y tritio) se unen para formar un núcleo más pesado (helio) liberando enormes cantidades de energía neta. En 2026 convergen dos vías: confinamiento inercial por láser (NIF en Lawrence Livermore logrando ganancias Q > 1.5) y confinamiento magnético con imanes superconductores de alta temperatura (SPARC de Commonwealth Fusion Systems e ITER).",

        "computacion cuantica" to "La computación cuántica procesa información empleando los principios de superposición cuántica y entrelazamiento con qubits. En 2026 la industria ha superado el hito de los qubits lógicos con corrección cuántica de errores (QEC), donde un conjunto entrelazado de qubits físicos suprime exponencialmente la tasa de desfasaje y relajación térmica.",

        "artemis" to "El programa Artemis de la NASA encabeza el regreso de la humanidad a la Luna: Artemis II transporta una tripulación de cuatro astronautas en una trayectoria de sobrevuelo lunar en la nave Orión, sentando las bases operativas para el alunizaje tripulado en el polo sur lunar con la Starship HLS en Artemis III.",

        "starship" to "Starship de SpaceX es el vehículo de lanzamiento orbital completamente reutilizable más potente de la historia. Mide 121 metros de altura y es capaz de situar más de 100 toneladas en órbita baja terrestre, destacando por su captura en pleno vuelo con los brazos mecánicos ('Mechazilla') de la torre de lanzamiento y pruebas de transferencia de propergoles en microgravedad.",

        "europa clipper" to "La misión Europa Clipper de la NASA navega hacia el sistema de Júpiter con el objetivo de investigar la luna helada Europa. Cuenta con un conjunto de radar penetrador de hielo, magnetómetros y espectrómetros infrarrojos para evaluar el espesor de la corteza de hielo y la habitabilidad de su océano subterráneo líquido.",

        "agujeros negros" to "Un agujero negro es una concentración extrema de masa cuya gravedad curva el espaciotiempo hasta generar un horizonte de sucesos del que ni siquiera la luz puede escapar. La astrofísica moderna los clasifica en estelares, de masa intermedia y supermasivos en el núcleo de galaxias.",

        "relatividad general" to "Formulada por Albert Einstein en 1915, la Teoría de la Relatividad General describe la gravedad no como una fuerza a distancia, sino como la manifestación geométrica de la curvatura del espaciotiempo inducida por la presencia de energía y momento.",

        "mecanica cuantica" to "La mecánica cuántica es el marco físico fundamental que describe el comportamiento de la materia y la energía a escalas atómicas y subatómicas. Sus pilares son el principio de superposición, la cuantización de magnitudes físicas, la dualidad onda-partícula y el principio de indeterminación de Heisenberg.",

        "ondas gravitacionales" to "Las ondas gravitacionales son ondulaciones del tejido del espaciotiempo generadas por la aceleración de masas masivas asimétricas (fusión de agujeros negros y estrellas de neutrones). Son detectadas en alta frecuencia por LIGO, Virgo y KAGRA, y en frecuencias de nanohercios por las redes de sincronización de púlsares (NANOGrav, EPTA).",

        "materia oscura" to "La materia oscura es una forma hipotética de materia que no emite ni interactúa con la radiación electromagnética pero compone aproximadamente el 85% de la masa total del universo, evidenciada por las curvas de rotación galáctica, las lentes gravitacionales y la estructura a gran escala cósmica."
    )
}
