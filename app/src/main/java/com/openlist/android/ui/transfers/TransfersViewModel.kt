package com.openlist.android.ui.transfers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openlist.android.data.repository.FileRepository
import com.openlist.android.domain.model.OfflineTask
import com.openlist.android.domain.model.TransferTask
import com.openlist.android.service.TransferManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OfflineTasksUiState(
    val tasks: List<OfflineTask> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

class TransfersViewModel(
    private val transferManager: TransferManager,
    private val fileRepository: FileRepository
) : ViewModel() {

    val localTransfers: StateFlow<List<TransferTask>> = transferManager.transfersFlow

    private val _offlineState = MutableStateFlow(OfflineTasksUiState())
    val offlineState: StateFlow<OfflineTasksUiState> = _offlineState.asStateFlow()

    fun loadOfflineTasks() {
        viewModelScope.launch {
            _offlineState.update { it.copy(isLoading = true, errorMessage = null) }
            fileRepository.getOfflineDownloadTasks().fold(
                onSuccess = { items ->
                    _offlineState.update {
                        it.copy(tasks = items, isLoading = false, errorMessage = null)
                    }
                },
                onFailure = { err ->
                    _offlineState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Unable to fetch server offline tasks"
                        )
                    }
                }
            )
        }
    }

    fun pauseTransfer(taskId: String) = transferManager.pauseTask(taskId)
    fun resumeOrRetryTransfer(taskId: String) = transferManager.resumeOrRetryTask(taskId)
    fun cancelTransfer(taskId: String) = transferManager.cancelTask(taskId)
    fun removeTransfer(taskId: String) = transferManager.deleteTask(taskId)
    fun clearCompleted() = transferManager.clearCompleted()

    companion object {
        fun factory(
            transferManager: TransferManager,
            fileRepository: FileRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return TransfersViewModel(transferManager, fileRepository) as T
            }
        }
    }
}
