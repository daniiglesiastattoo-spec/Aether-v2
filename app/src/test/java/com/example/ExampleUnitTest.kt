package com.example

import com.example.manager.VoiceManagerImpl
import org.junit.Assert.*
import org.junit.Test

/**
 * Example local unit test, which will execute on the development machine (host).
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
class ExampleUnitTest {
  @Test
  fun addition_isCorrect() {
    assertEquals(4, 2 + 2)
  }

  @Test
  fun voiceManager_normalizesAetherAsSingleProperWord() {
    assertEquals("Soy Aether.", VoiceManagerImpl.prepareSpeechText("Soy **AETHER**."))
    assertEquals("Hola, soy Aether, tu compañero.", VoiceManagerImpl.prepareSpeechText("Hola, soy A-E-T-H-E-R, tu compañero."))
    assertEquals("Aether está activo.", VoiceManagerImpl.prepareSpeechText("A.E.T.H.E.R. está activo."))
    assertEquals("Aether responde.", VoiceManagerImpl.prepareSpeechText("aether responde."))
  }
}
