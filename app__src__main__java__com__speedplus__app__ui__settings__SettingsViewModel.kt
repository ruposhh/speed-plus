package com.speedplus.app.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.speedplus.app.data.HistoryRecord
import com.speedplus.app.data.HistoryStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SettingsViewModel(app: Application) : AndroidViewModel(app) {

    private val store = HistoryStore.get(app)

    private val _saveEnabled = MutableStateFlow(store.enabled)
    val saveEnabled: StateFlow<Boolean> = _saveEnabled.asStateFlow()

    private val _records = MutableStateFlow<List<HistoryRecord>>(emptyList())
    val records: StateFlow<List<HistoryRecord>> = _records.asStateFlow()

    fun setSaveEnabled(on: Boolean) {
        store.enabled = on
        _saveEnabled.value = on
    }

    fun load() {
        viewModelScope.launch { _records.value = store.all() }
    }

    fun clear() {
        viewModelScope.launch {
            store.clear()
            _records.value = emptyList()
        }
    }
}
