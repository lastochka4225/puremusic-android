package dev.puremusic.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.puremusic.android.domain.answerTasteCalibration
import dev.puremusic.android.domain.startTasteCalibration
import dev.puremusic.android.playback.EQ_TASTE_LABELS
import kotlin.random.Random

@Composable
fun TasteCalibrationDialog(
    initialTaste: List<Float>,
    onPreview: (List<Float>) -> Unit,
    onApply: (List<Float>) -> Unit,
    onCancel: (List<Float>) -> Unit,
) {
    val original = remember { initialTaste.toList() }
    var progress by remember { mutableStateOf(startTasteCalibration(original, Random.nextBoolean())) }

    LaunchedEffect(progress.trial, progress.finished) {
        val trial = progress.trial
        if (trial != null) {
            onPreview(if (trial.candidateIsA) trial.candidateTaste else trial.baseTaste)
        } else if (progress.finished) {
            onApply(progress.resultTaste)
        }
    }

    Dialog(onDismissRequest = { onCancel(original) }) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(20.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Калибровка вкуса A/B", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    "Сравните два варианта звучания. Нажимайте «Слушать A» / «Слушать B», затем выберите лучший. Трек должен играть.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val trial = progress.trial
                if (trial != null) {
                    val axis = EQ_TASTE_LABELS.getOrElse(trial.axisIndex) { "Ось" }
                    Text(
                        "Ось ${trial.axisIndex + 1} из 5: $axis · ${if (trial.stage == 0) "вариант выше" else "вариант ниже"}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                onPreview(if (trial.candidateIsA) trial.candidateTaste else trial.baseTaste)
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Слушать A") }
                        OutlinedButton(
                            onClick = {
                                onPreview(if (trial.candidateIsA) trial.baseTaste else trial.candidateTaste)
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Слушать B") }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                progress = answerTasteCalibration(
                                    progress,
                                    candidateChosen = trial.candidateIsA,
                                    nextCandidateIsA = Random.nextBoolean(),
                                )
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("A лучше") }
                        OutlinedButton(
                            onClick = {
                                progress = answerTasteCalibration(
                                    progress,
                                    candidateChosen = !trial.candidateIsA,
                                    nextCandidateIsA = Random.nextBoolean(),
                                )
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("B лучше") }
                    }
                    Text(
                        "Порядок A/B случайный — это слепая проба. Всего до 10 сравнений.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { onCancel(original) }) { Text("Отмена") }
                }
            }
        }
    }
}
