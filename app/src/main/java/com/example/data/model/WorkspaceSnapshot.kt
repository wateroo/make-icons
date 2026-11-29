package com.example.data.model

data class BindingSnapshot(
    val iconId: String,
    val componentInfo: String,
    val isDynamicCalendar: Boolean,
    val matchConfidence: Float,
    val packageName: String = "",
    val packId: String? = null,
    val sourcePackName: String = "",
    val isActive: Boolean = true
)

data class WorkspaceSnapshot(
    val description: String,
    val globalRecipeJson: String,
    val iconOverrides: Map<String, String?>,
    val bindings: List<BindingSnapshot>
)

class UndoRedoManager(private val maxHistory: Int = 25) {
    private val undoStack = ArrayDeque<WorkspaceSnapshot>()
    private val redoStack = ArrayDeque<WorkspaceSnapshot>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoLabel: String? get() = undoStack.lastOrNull()?.description
    val redoLabel: String? get() = redoStack.lastOrNull()?.description

    fun recordBeforeMutation(snapshot: WorkspaceSnapshot) {
        if (undoStack.size >= maxHistory) {
            undoStack.removeFirst()
        }
        undoStack.addLast(snapshot)
        redoStack.clear()
    }

    fun undo(currentSnapshot: WorkspaceSnapshot): WorkspaceSnapshot? {
        if (undoStack.isEmpty()) return null
        val previous = undoStack.removeLast()
        if (redoStack.size >= maxHistory) {
            redoStack.removeFirst()
        }
        redoStack.addLast(currentSnapshot)
        return previous
    }

    fun redo(currentSnapshot: WorkspaceSnapshot): WorkspaceSnapshot? {
        if (redoStack.isEmpty()) return null
        val next = redoStack.removeLast()
        if (undoStack.size >= maxHistory) {
            undoStack.removeFirst()
        }
        undoStack.addLast(currentSnapshot)
        return next
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }
}
