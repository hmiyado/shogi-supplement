package dev.miyado.shogisupplement

import org.jetbrains.compose.resources.stringResource
import dev.miyado.shogisupplement.ui.generated.resources.*

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import android.content.Context
import dev.miyado.shogisupplement.db.AppDatabase
import dev.miyado.shogisupplement.db.BlunderRecord
import dev.miyado.shogisupplement.drill.DrillJudge
import dev.miyado.shogisupplement.drill.EngineDrillSecondaryJudge
import dev.miyado.shogisupplement.engine.Engine
import dev.miyado.shogisupplement.engine.InvariantDrillEngine
import dev.miyado.shogisupplement.engine.UsiEngineProcess
import dev.miyado.shogisupplement.ui.common.ShogiThinTopBar
import dev.miyado.shogisupplement.ui.drill.DrillQuestionContent
import dev.miyado.shogisupplement.ui.drill.DrillResultContent
import dev.miyado.shogisupplement.ui.drill.DrillUiState
import dev.miyado.shogisupplement.drill.DrillMode
import dev.miyado.shogisupplement.ui.drill.DrillViewModel
import java.io.File

// 共通の表示とViewModelは:uiに置き、Android専用のエンジンfactoryだけをここで組み立てる。
// LocalContextを必要とするトップのDrillScreenはandroidAppに残す。

/** Androidの二次判定。判定ごとに端末Engineを起動し、2局面を解析してから終了する。 */
private fun androidJudgeWithEngine(context: Context): suspend (BlunderRecord, String) -> DrillJudge.DrillResult =
    { blunder, userMoveUsi ->
        try {
            val appContext = context.applicationContext
            val appInfo = appContext.applicationInfo
            val evalDir = File(appContext.filesDir, "eval")
            val engine = UsiEngineProcess.create(appInfo, evalDir)
            try {
                EngineDrillSecondaryJudge(InvariantDrillEngine(engine)).judge(blunder, userMoveUsi)
            } finally {
                engine.quit()
            }
        } catch (e: Exception) {
            // エンジン起動失敗: 不正解として返す
            DrillJudge.DrillResult(
                isCorrect = false,
                lossWp = Double.NaN,
                userMoveUsi = userMoveUsi,
                bestMoveUsi = blunder.bestUsi,
                reason = DrillJudge.Reason.ENGINE_EVAL,
            )
        }
    }

/**
 * Android用 engineFactory 実装。読み筋のオンデマンド延長（結果画面の「最善」タブ）向け。
 * ReportViewModel（MainViewModel.createEngine）と同じく、呼び出しごとに使い捨てプロセスを
 * 生成する（PvExtensionRunner が延長解析後に無条件で quit() を呼ぶため無害）。
 */
private fun androidDrillEngineFactory(context: Context): () -> Engine = {
    val appContext = context.applicationContext
    val appInfo = appContext.applicationInfo
    val evalDir = File(appContext.filesDir, "eval")
    UsiEngineProcess.create(appInfo, evalDir)
}

// ─── ドリルルートComposable ──────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DrillScreen(
    onBack: () -> Unit,
    mode: DrillMode = DrillMode.NORMAL,
    vm: DrillViewModel = run {
        val context = LocalContext.current
        val app = context.applicationContext as ShogiApp
        viewModel(
            key = "drill-${mode.name}",
            factory = DrillViewModel.factory(
                mode = mode,
                gameRepository = AppDatabase.gameRepository(context),
                drillRepository = AppDatabase.drillRepository(context),
                settingsRepository = AppDatabase.settingsRepository(context),
                judgeWithEngine = remember(context) { androidJudgeWithEngine(context) },
                engineFactory = remember(context) { androidDrillEngineFactory(context) },
                drillAttemptSync = app.uploadOrchestrator,
            ),
        )
    },
) {
    val state by vm.state.collectAsState()
    val evalDisplay by vm.evalDisplay.collectAsState()
    val pvExtState by vm.pvExtState.collectAsState()
    val studyState by vm.studyState.collectAsState()
    // 画面を離れるときは検討を畳む（ViewModelは画面より長く生きる）。
    val leave = { vm.endStudy(); onBack() }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, vm) {
        vm.setTimerPaused(!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> vm.setTimerPaused(true)
                Lifecycle.Event.ON_RESUME -> vm.setTimerPaused(false)
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            vm.setTimerPaused(true)
        }
    }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            ShogiThinTopBar(title = stringResource(if (mode == DrillMode.MATE) Res.string.drill_mate_title else Res.string.drill_title), onBack = leave)
            Box(Modifier.fillMaxSize()) {
            when (val s = state) {
                is DrillUiState.Loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }

                is DrillUiState.NoCandidates -> {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                stringResource(if (mode == DrillMode.MATE) Res.string.drill_mate_empty_title else Res.string.drill_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(if (mode == DrillMode.MATE) Res.string.drill_mate_empty_body else Res.string.drill_empty_body),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(16.dp))
                            Button(onClick = leave) { Text(stringResource(Res.string.drill_back_home)) }
                        }
                    }
                }

                is DrillUiState.Question -> {
                    DrillQuestionContent(
                        state = s,
                        onSquareTapped = vm::onSquareTapped,
                        onHandPieceTapped = vm::onHandPieceTapped,
                        onPromoteDecision = vm::onPromoteDecision,
                        onSurrender = vm::onSurrender,
                        onUndoMove = vm::undoLastMove,
                        onResetMoves = vm::resetMoves,
                        onSubmitAnswer = vm::submitAnswer,
                    )
                }

                is DrillUiState.Result -> {
                    DrillResultContent(
                        result = s.drillResult,
                        blunder = s.blunder,
                        sfenBefore = s.sfenBefore,
                        flip = s.flip,
                        readPv = s.readPv,
                        evalDisplay = evalDisplay,
                        pvExtState = pvExtState,
                        onExtendBestPv = vm::extendBestPv,
                        onExtendUserLine = vm::extendUserLine,
                        userLineExtension = s.userLineExtension,
                        studyState = studyState,
                        study = vm.studyController,
                        onNext = vm::loadNextQuestion,
                        onBack = leave,
                        elapsedMs = s.elapsedMs,
                    )
                }
            }
        }
        }
    }
}
