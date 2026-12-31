package app.m1k3.ai.assistant.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.m1k3.ai.assistant.design.components.DownloadArrival
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.assistant.ear.Ear
import app.m1k3.ai.assistant.ear.EarSttEngine
import app.m1k3.ai.assistant.ear.EarStore
import app.m1k3.ai.assistant.ear.PhoneMic
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.stt.AndroidSttEngine
import app.m1k3.ai.assistant.stt.ChoosingSttEngine
import app.m1k3.ai.domain.download.DownloadKind
import app.m1k3.ai.domain.ear.EarCopy
import app.m1k3.ai.domain.ear.EarPack
import app.m1k3.ai.domain.stt.SttEngine
import app.m1k3.ai.domain.tts.VoicePackState
import org.koin.compose.koinInject

/*
 * M1K3's ears on the screen: which recogniser listens, and the two places they are asked for (Settings > Voice, and
 * the recorder's list, where the want for them is felt).
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file); the row follows SettingsScreen's OwnVoiceRow.
 * Confidence 0.65: not seen on a phone.
 */

/**
 * What listens in voice mode and dictation: M1K3's ears where they are on the phone, know its language and have given no
 * trouble, and the phone's own recogniser everywhere else, picked as each listen begins. The caller releases it.
 */
@Composable
internal fun rememberSpeechEngine(): SttEngine {
    val context = LocalContext.current
    val ear: Ear = koinInject()
    val store: EarStore = koinInject()
    return remember {
        var hearing: Pair<String, EarSttEngine>? = null
        ChoosingSttEngine(
            ears = {
                val language = EarPack.languageFor(phoneLanguages(context))
                if (language == null || ear.trouble.value || !store.isInstalled) {
                    null
                } else {
                    (hearing?.takeIf { it.first == language } ?: (language to EarSttEngine(ear, language, openMic = { PhoneMic.open(context) }, onTrouble = ear::gaveTrouble)))
                        .also { hearing = it }
                        .second
                }
            },
            phone = AndroidSttEngine(context),
        )
    }
}

/** Whether the ears know this phone's first language. */
@Composable
internal fun earsKnowThisPhone(): Boolean = EarPack.languageFor(phoneLanguages(LocalContext.current)) != null

/** The phone's languages, first choice first ("en-IE"). */
internal fun phoneLanguages(context: android.content.Context): List<String> {
    val locales = context.resources.configuration.locales
    return List(locales.size()) { locales[it].toLanguageTag() }
}

@Composable
internal fun EarsLine(state: VoicePackState) {
    val arriving = state as? VoicePackState.Downloading
    if (arriving == null) {
        Text(EarCopy.line(state, knows = earsKnowThisPhone()), style = MaterialTheme.typography.bodySmall, color = MaColors.TextMuted, modifier = Modifier.padding(top = 2.dp))
        return
    }
    val percent = (arriving.fraction * 100).toInt()
    DownloadArrival(
        kind = DownloadKind.EARS,
        title = EarCopy.TITLE.uppercase(),
        line = EarCopy.FROM,
        count = "$percent%",
        percent = percent,
        animate = rememberMotionAllowed(),
        modifier = Modifier.padding(top = 6.dp),
    )
}

/** Download, Cancel, Remove or Try again. The line beside it names the size and the host: the touch is the yes. */
@Composable
internal fun EarsButton(
    store: EarStore,
    state: VoicePackState,
) {
    when (state) {
        // Nothing to fetch for a phone they cannot hear.
        VoicePackState.NotInstalled -> if (earsKnowThisPhone()) TextButton(onClick = feel(onClick = store::install)) { Text("Download") }
        is VoicePackState.Downloading -> TextButton(onClick = feel(onClick = store::cancel)) { Text("Cancel") }
        VoicePackState.Installed -> TextButton(onClick = feel(onClick = store::remove)) { Text("Remove") }
        is VoicePackState.Failed -> TextButton(onClick = feel(onClick = store::install)) { Text("Try again") }
    }
}

/** The recorder's own way to the ears, until they are here, on a phone they can hear. Removing them is Settings'. */
@Composable
internal fun EarsOffer(modifier: Modifier = Modifier) {
    val store: EarStore = koinInject()
    val state by store.state.collectAsState()
    if (state == VoicePackState.Installed || !earsKnowThisPhone()) return
    Row(modifier = modifier.fillMaxWidth().padding(horizontal = MaSpacing.xs).testTag("ears_offer"), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(EarCopy.TITLE, style = MaterialTheme.typography.bodyLarge, color = MaColors.TextPrimary)
            EarsLine(state)
        }
        EarsButton(store, state)
    }
}
