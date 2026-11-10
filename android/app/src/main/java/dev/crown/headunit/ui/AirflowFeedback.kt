package dev.crown.headunit.ui

import dev.crown.headunit.model.Airflow
import dev.crown.headunit.model.VehicleState

/** Filled selection follows confirmed flags; the requested target gets a separate changing marker. */
fun CrownButton.airflowFeedback(state:VehicleState,mode:Airflow) {
    selectedState=state.airflow==mode
    pendingState=state.airflowChanging && state.requestedAirflow==mode
    contentDescription="Airflow ${mode.name.lowercase().replace('_',' ')}" + if(pendingState)", requested; changing" else ""
}
