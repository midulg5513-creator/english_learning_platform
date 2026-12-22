package com.xnotes.english

import android.util.Log

internal object StudyAgentDebug {
    private const val TAG = "StudyAgent"

    fun routed(task: StudyTask, local: Boolean, model: Boolean) {
        Log.d(TAG, "route task=$task local=$local model=$model")
    }

    fun modelCall(task: StudyTask) = Log.d(TAG, "model_call task=$task")

    fun failure(task: StudyTask?, reason: String) {
        Log.w(TAG, "failure task=${task ?: "unknown"} reason=${reason.take(160)}")
    }
}
