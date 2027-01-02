package xyz.draumaz.tabletka.features.lock

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.data.store.ProfileManager
import xyz.draumaz.tabletka.design.*
import xyz.draumaz.tabletka.domain.DisclosureTier
import xyz.draumaz.tabletka.domain.LibraryMode
import xyz.draumaz.tabletka.domain.UserProfile

@Composable
fun AppLockScreen(
    profiles: ProfileManager,
    onUnlockMain: () -> Unit,
    onUnlockDecoy: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }

    fun submit(code: String) {
        when (profiles.verifyPin(code)) {
            ProfileManager.UnlockResult.MAIN -> { pin = ""; error = false; onUnlockMain() }
            ProfileManager.UnlockResult.DECOY -> { pin = ""; error = false; onUnlockDecoy() }
            ProfileManager.UnlockResult.INVALID -> { pin = ""; error = true }
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            BadgeIcon(Icons.Rounded.Lock, Tone.Primary)
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMediumEmphasized)
            Spacer(Modifier.height(6.dp))
            Text(
                if (error) stringResource(R.string.pin_incorrect) else stringResource(R.string.enter_passcode),
                style = MaterialTheme.typography.bodyMedium,
                color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(4) { idx ->
                    val filled = idx < pin.length
                    val dotScale by animateFloatAsState(if (filled) 1f else 0.76f,
                        MaterialTheme.motionScheme.fastSpatialSpec(), label = "passcode dot")
                    val color by animateColorAsState(
                        if (filled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                        MaterialTheme.motionScheme.defaultEffectsSpec(), label = "passcode fill",
                    )
                    Box(Modifier.size(16.dp).graphicsLayer { scaleX = dotScale; scaleY = dotScale }.background(color, CircleShape))
                }
            }
            Spacer(Modifier.height(32.dp))
            val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("", "0", "del"))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                rows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        row.forEach { key ->
                            if (key.isEmpty()) {
                                Spacer(Modifier.size(72.dp))
                            } else {
                                Box(
                                    Modifier.size(72.dp).clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .cardAction(pressedScale = 0.87f) {
                                            error = false
                                            if (key == "del") {
                                                if (pin.isNotEmpty()) pin = pin.dropLast(1)
                                            } else if (pin.length < 4) {
                                                pin += key
                                                if (pin.length == 4) submit(pin)
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (key == "del") Icon(Icons.AutoMirrored.Rounded.Backspace, stringResource(R.string.delete))
                                    else Text(key, style = MaterialTheme.typography.headlineSmallEmphasized.copy(fontFeatureSettings = "tnum"))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun OnboardingSheet(
    profile: UserProfile,
    onComplete: (UserProfile) -> Unit,
    onImportNow: () -> Unit,
) {
    var mode by remember { mutableStateOf(profile.libraryMode) }
    var tier by remember { mutableStateOf(profile.disclosureTier) }
    DetailSheet(stringResource(R.string.welcome_title), dismiss = { onComplete(profile.copy(libraryMode = mode, disclosureTier = tier, onboardingDone = true)) }) {
        Text(
            stringResource(R.string.welcome_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(stringResource(R.string.catalog_view), style = MaterialTheme.typography.titleMediumEmphasized)
        ChoiceStrip(LibraryMode.entries, mode, { stringResource(it.labelRes) }) { mode = it }
        Text(
            if (mode == LibraryMode.MEDICAL) stringResource(R.string.catalog_medical_hint)
            else stringResource(R.string.catalog_full_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(stringResource(R.string.detail_level), style = MaterialTheme.typography.titleMediumEmphasized)
        ChoiceStrip(DisclosureTier.entries, tier, { stringResource(it.labelRes) }) { tier = it }
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
            Text(
                stringResource(R.string.medical_disclaimer),
                Modifier.padding(14.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                textAlign = TextAlign.Start,
            )
        }
        SpringButton(
            onClick = { onComplete(profile.copy(libraryMode = mode, disclosureTier = tier, onboardingDone = true)) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
        ) {
            Icon(Icons.Rounded.Science, null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.start_journaling))
        }
        SpringOutlinedButton(
            onClick = {
                onComplete(profile.copy(libraryMode = mode, disclosureTier = tier, onboardingDone = true))
                onImportNow()
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Icon(Icons.Rounded.MedicalServices, null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.import_existing))
        }
    }
}
