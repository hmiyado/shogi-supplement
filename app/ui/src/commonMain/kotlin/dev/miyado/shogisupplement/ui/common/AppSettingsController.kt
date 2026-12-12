package dev.miyado.shogisupplement.ui.common

import dev.miyado.shogisupplement.crash.RecoveryDiagnostic
import dev.miyado.shogisupplement.crash.sanitizeRecoveryDiagnostic
import dev.miyado.shogisupplement.db.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 画面をまたいで効く表示設定を保持し、保存と同時に反映する。
 *
 * @param scope 読み込みと保存を回すスコープ。ホストの生存期間に合わせる。
 */
class AppSettingsController(
    private val settingsRepository: SettingsRepository,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = defaultIoDispatcher,
    private val onDiagnostic: (RecoveryDiagnostic) -> Unit = {},
) {

    private val _themeMode = MutableStateFlow("system")
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    /** 盤と駒の表示スタイル（"normal" or "simple"）。 */
    private val _boardStyle = MutableStateFlow("normal")
    val boardStyle: StateFlow<String> = _boardStyle.asStateFlow()

    /** 形勢の表示単位（"cp" or "wp"）。 */
    private val _evalDisplay = MutableStateFlow("cp")
    val evalDisplay: StateFlow<String> = _evalDisplay.asStateFlow()

    private val _skipSideConfirm = MutableStateFlow(false)
    val skipSideConfirm: StateFlow<Boolean> = _skipSideConfirm.asStateFlow()

    init {
        scope.launch {
            try {
                val loaded = withContext(ioDispatcher) {
                    LoadedSettings(
                        themeMode = settingsRepository.getThemeMode(),
                        boardStyle = settingsRepository.getBoardStyle(),
                        evalDisplay = settingsRepository.getEvalDisplay(),
                        skipSideConfirm = settingsRepository.getSkipSideConfirm(),
                    )
                }
                _themeMode.value = loaded.themeMode
                _boardStyle.value = loaded.boardStyle
                _evalDisplay.value = loaded.evalDisplay
                _skipSideConfirm.value = loaded.skipSideConfirm
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                onDiagnostic(sanitizeRecoveryDiagnostic("settings.load", e))
            }
        }
    }

    fun saveThemeMode(mode: String) = save(mode, _themeMode, settingsRepository::saveThemeMode)

    fun saveBoardStyle(style: String) = save(style, _boardStyle, settingsRepository::saveBoardStyle)

    fun saveEvalDisplay(mode: String) = save(mode, _evalDisplay, settingsRepository::saveEvalDisplay)

    fun saveSkipSideConfirm(skip: Boolean) =
        save(skip, _skipSideConfirm, settingsRepository::saveSkipSideConfirm)

    private fun <T> save(value: T, state: MutableStateFlow<T>, persist: (T) -> Unit) {
        scope.launch {
            withContext(ioDispatcher) { persist(value) }
            state.value = value
        }
    }

    private data class LoadedSettings(
        val themeMode: String,
        val boardStyle: String,
        val evalDisplay: String,
        val skipSideConfirm: Boolean,
    )
}
