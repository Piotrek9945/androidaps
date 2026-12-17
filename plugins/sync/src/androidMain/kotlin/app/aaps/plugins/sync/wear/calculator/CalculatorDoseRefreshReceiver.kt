package app.aaps.plugins.sync.wear.calculator

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * The Cukrzyca app sends [ACTION] after it added a meal to the diabetes-calculator backend (local patch, branch
 * calculator-dose). AAPS does not see such a meal, so it asks the backend for the dose again. Harmless if abused: it only
 * triggers one read-only request.
 */
class CalculatorDoseRefreshReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION) CalculatorDose.current?.externalRequests?.tryEmit(Unit)
    }

    companion object {

        const val ACTION = "pl.diabetes.mobile.MEAL_ADDED"
    }
}
