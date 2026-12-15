package app.aaps.plugins.sync.wear.calculator

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class CalculatorDoseTest {

    private val now = 1_800_000_000_000L

    @Test
    fun parsesTheBackendReply() {
        val dose = CalculatorDose.parse("""{"dose":2.3,"state":"OK","readingAt":1797344099919,"computedAt":1797344325245}""")

        assertThat(dose).isEqualTo(BolusNow(2.3, "OK", 1797344099919, 1797344325245))
    }

    @Test
    fun unreadableOrEmptyReplyIsNull() {
        assertThat(CalculatorDose.parse("<html>login</html>")).isNull()
        assertThat(CalculatorDose.parse("{}")).isNull()
    }

    @Test
    fun formatsEachState() {
        assertThat(CalculatorDose.format(BolusNow(2.345, "OK"), now, now)).isEqualTo("podaj 2.3U")
        assertThat(CalculatorDose.format(BolusNow(0.3, "NONE"), now, now)).isEqualTo("-")
        assertThat(CalculatorDose.format(BolusNow(3.1, "BLOCKED"), now, now)).isEqualTo("0!")
        assertThat(CalculatorDose.format(BolusNow(null, "UNAVAILABLE"), now, now)).isEqualTo("?")
    }

    @Test
    fun unknownOrOldDoseIsAQuestionMark() {
        assertThat(CalculatorDose.format(null, 0, now)).isEqualTo("?")
        assertThat(CalculatorDose.format(BolusNow(2.0, "OK"), now - CalculatorDose.MAX_AGE_MS - 1, now)).isEqualTo("?")
        assertThat(CalculatorDose.format(BolusNow(2.0, "OK"), now - CalculatorDose.MAX_AGE_MS, now)).isEqualTo("podaj 2.0U")
    }

    @Test
    fun widgetTextAndTone() {
        assertThat(CalculatorDose.widget(BolusNow(6.14, "OK"), now, now)).isEqualTo(CalculatorDose.Widget("6,1 U", CalculatorDose.Widget.Tone.GIVE))
        assertThat(CalculatorDose.widget(BolusNow(0.3, "NONE"), now, now)).isEqualTo(CalculatorDose.Widget("0 U", CalculatorDose.Widget.Tone.NOTHING))
        assertThat(CalculatorDose.widget(BolusNow(3.1, "BLOCKED"), now, now)).isEqualTo(CalculatorDose.Widget("0 U", CalculatorDose.Widget.Tone.BLOCKED))
        assertThat(CalculatorDose.widget(BolusNow(2.0, "OK"), now - CalculatorDose.MAX_AGE_MS - 1, now).tone).isEqualTo(CalculatorDose.Widget.Tone.UNKNOWN)
    }
}
