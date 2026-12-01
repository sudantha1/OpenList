package com.openlist.android.ui.transfers

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openlist.android.data.repository.FileRepository
import com.openlist.android.domain.model.OfflineTask
import com.openlist.android.domain.model.TransferStatus
import com.openlist.android.domain.model.TransferTask
import com.openlist.android.service.TransferManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class LocalTransfersUiState(
    val tasks: List<TransferTask> = emptyList(),
    val activeCount: Int = 0,
    val hasClearableTasks: Boolean = false
)

@Immutable
data class OfflineTasksUiState(
    val tasks: List<OfflineTask> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

class TransfersViewModel(
    private val transferManager: TransferManager,
    private val fileRepository: FileRepository
) : ViewModel() {

    val localTransfersState: StateFlow<LocalTransfersUiState> = transferManager.transfersFlow
        .map { list ->
            LocalTransfersUiState(
                tasks = list,
                activeCount = list.count {
                    it.status == TransferStatus.RUNNING || it.status == TransferStatus.QUEUED
                },
                hasClearableTasks = list.any {
                    it.status == TransferStatus.COMPLETED || it.status == TransferStatus.CANCELED
                }
            )
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LocalTransfersUiState())

    private val _offlineState = MutableStateFlow(OfflineTasksUiState())
    val offlineState: StateFlow<OfflineTasksUiState> = _offlineState.asStateFlow()

    fun loadOfflineTasks() {
        viewModelScope.launch {
            _offlineState.update { it.copy(isLoading = true, errorMessage = null) }
            fileRepository.getOfflineDownloadTasks().fold(
                onSuccess = { items ->
                    val uniqueNamed = kotlinx.coroutines.withContext(Dispatchers.Default) {
                        items.mapIndexed { index, task ->
                            val cleanName = task.name.ifBlank { task.id.ifBlank { "task_$index" } }
                            task.copy(name = cleanName)
                        }.distinctBy { it.name }
                    }
                    _offlineState.update {
                        it.copy(tasks = uniqueNamed, isLoading = false, errorMessage = null)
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
