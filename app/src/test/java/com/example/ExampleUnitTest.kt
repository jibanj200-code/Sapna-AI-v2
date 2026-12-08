package com.example

import com.example.data.BrainMemoryMerger
import com.example.model.FindCameraMode
import com.example.model.FlashlightMode
import com.example.model.SapnaMood
import com.example.model.SapnaPreferences
import com.example.model.SapnaVoiceTone
import com.example.service.WakePhraseMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
  @Test
  fun voiceTones_includeLovelyWithDirective() {
    val lovely = SapnaVoiceTone.LOVELY
    assertEquals("Lovely", lovely.label)
    assertTrue(lovely.toneDirective.contains("romantic", ignoreCase = true))
    assertTrue(lovely.toneDirective.contains("emotional", ignoreCase = true))
    assertTrue(lovely.description.contains("Romantic", ignoreCase = true))
    assertTrue(SapnaVoiceTone.entries.containsAll(listOf(
      SapnaVoiceTone.WARM,
      SapnaVoiceTone.LOVELY,
      SapnaVoiceTone.GENTLE,
      SapnaVoiceTone.SMOOTH,
    )))
    assertTrue(SapnaMood.entries.containsAll(listOf(
      SapnaMood.WARM,
      SapnaMood.AFFECTIONATE,
      SapnaMood.EMPATHETIC,
      SapnaMood.REASSURING,
      SapnaMood.CURIOUS,
      SapnaMood.CHEERFUL,
      SapnaMood.CALM,
    )))
  }

  @Test
  fun defaultPreferences_haveExpectedDefaults() {
    val prefs = SapnaPreferences()
    assertEquals(SapnaVoiceTone.WARM, prefs.voiceTone)
    assertEquals("", prefs.customBrainDetails)
    assertFalse(prefs.appLockEnabled)
    assertTrue(prefs.wakeWordEnabled)
    assertTrue(prefs.autoLearnBrain)
    assertTrue(FindCameraMode.entries.containsAll(listOf(
      FindCameraMode.OFF,
      FindCameraMode.BACK,
      FindCameraMode.FRONT,
      FindCameraMode.BOTH_CYCLE,
    )))
    assertTrue(FlashlightMode.entries.containsAll(listOf(
      FlashlightMode.OFF,
      FlashlightMode.ON,
      FlashlightMode.BLINK,
    )))
  }

  @Test
  fun wakePhraseMatcher_matchesActivateAndFindCommands() {
    val activate = WakePhraseMatcher.match("Hey please Sapna activate now")
    assertTrue(activate.matched)
    assertFalse(activate.findDeviceIntent)

    val find = WakePhraseMatcher.match("Sapna find my phone please")
    assertTrue(find.matched)
    assertTrue(find.findDeviceIntent)

    val findHindi = WakePhraseMatcher.match("Sapna mera phone kahan hai")
    assertTrue(findHindi.matched)
    assertTrue(findHindi.findDeviceIntent)

    val noise = WakePhraseMatcher.match("good morning weather today")
    assertFalse(noise.matched)
  }

  @Test
  fun brainMemoryMerger_addsDeduplicatesReplacesRemovesAndClears() {
    val step1 = BrainMemoryMerger.apply("", "Name: Rahul", "add")
    assertEquals("• Name: Rahul", step1)

    val step2 = BrainMemoryMerger.apply(step1, "Favorite drink: Chai", "add")
    assertEquals("• Name: Rahul\n• Favorite drink: Chai", step2)

    // Deduplication preserves existing lines cleanly
    val deduped = BrainMemoryMerger.apply(step2, "favorite drink: chai", "add")
    assertEquals("• Name: Rahul\n• Favorite drink: Chai", deduped)

    // Single-key fact update replaces older entry with same key prefix
    val updatedName = BrainMemoryMerger.apply(deduped, "Name: Aarav", "add")
    assertEquals("• Favorite drink: Chai\n• Name: Aarav", updatedName)

    // Remove matching memory
    val removed = BrainMemoryMerger.apply(updatedName, "Chai", "remove")
    assertEquals("• Name: Aarav", removed)

    // Clear all memories
    val cleared = BrainMemoryMerger.apply(removed, "", "clear_all")
    assertEquals("", cleared)
  }
}
