package com.github.jvsena42.mandacaru.presentation.ui.screens.logs

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jvsena42.mandacaru.R
import com.github.jvsena42.mandacaru.common.runSuspendCatching
import com.github.jvsena42.mandacaru.domain.floresta.FlorestaDaemon
import com.github.jvsena42.mandacaru.domain.logs.LogFiles
import com.github.jvsena42.mandacaru.domain.logs.LogRedactor
import com.github.jvsena42.mandacaru.presentation.utils.EventFlow
import com.github.jvsena42.mandacaru.presentation.utils.EventFlowImpl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

class DeveloperLogsViewModel(
    private val florestaDaemon: FlorestaDaemon,
    @field:SuppressLint("StaticFieldLeak") private val context: Context,
) : ViewModel(), EventFlow<DeveloperLogsEvents> by EventFlowImpl() {

    private val _uiState = MutableStateFlow(DeveloperLogsUiState())
    val uiState = _uiState.asStateFlow()

    private var pollJob: Job? = null

    init {
        observeLogs()
    }

    private fun observeLogs() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                val tail = LogFiles.tail(florestaDaemon.logFiles(), MAX_LINES)
                val lines = LogParser.parse(tail.joinToString("\n", transform = LogRedactor::redact))
                _uiState.update { it.copy(lines = lines, isLoading = false) }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    fun copiedToClipboard() {
        _uiState.update {
            it.copy(snackBarMessage = context.getString(R.string.logs_copied_to_clipboard))
        }
    }

    fun clearSnackBarMessage() {
        _uiState.update { it.copy(snackBarMessage = "") }
    }

    fun share() {
        viewModelScope.launch(Dispatchers.IO) {
            val logFiles = florestaDaemon.logFiles()
            if (logFiles.isEmpty()) {
                _uiState.update {
                    it.copy(snackBarMessage = context.getString(R.string.log_file_not_found))
                }
                return@launch
            }

            val cacheDir = File(context.cacheDir, "logs").apply { mkdirs() }
            val cachedLog = File(cacheDir, LogFiles.CURRENT)
            runSuspendCatching { LogRedactor.copyRedacted(logFiles, cachedLog) }.onFailure { error ->
                Log.e(TAG, "could not export the logs", error)
                cachedLog.delete()
                _uiState.update {
                    it.copy(snackBarMessage = context.getString(R.string.log_export_failed))
                }
                return@launch
            }

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                cachedLog
            )
            viewModelScope.sendEvent(DeveloperLogsEvents.ShareLogs(uri))
        }
    }

    override fun onCleared() {
        super.onCleared()
        pollJob?.cancel()
    }

    private companion object {
        const val TAG = "DeveloperLogsViewModel"
        const val MAX_LINES = 1000
        const val POLL_INTERVAL_MS = 1500L
    }
}
