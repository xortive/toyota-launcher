package dev.crown.headunit.model

import org.junit.Assert.*
import org.junit.Test

class AirflowPresentationTest {
    @Test fun requestDoesNotRewriteConfirmedOutletFlags() {
        val confirmed=VehicleState.demo()
        val requested=confirmed.withAirflowRequest(Airflow.FEET_WINDSHIELD)
        assertEquals(confirmed.windshield,requested.windshield)
        assertEquals(confirmed.face,requested.face); assertEquals(confirmed.feet,requested.feet)
        assertEquals(Airflow.FACE,requested.airflow); assertTrue(requested.airflowChanging)
    }
    @Test fun intermediateFeedbackRemainsVisibleUntilTheTargetIsConfirmed() {
        val selection=AirflowSelection(); var state=VehicleState.demo()
        assertTrue(selection.start(state.airflow,Airflow.FEET_WINDSHIELD))
        for(mode in listOf(Airflow.FACE_FEET,Airflow.FEET,Airflow.FEET_WINDSHIELD)) {
            state=state.simulate(VehicleAction.SelectAirflow(mode))
            val next=selection.feedback(state.airflow)
            val shown=state.withAirflowRequest(selection.target)
            assertEquals(mode,shown.airflow)
            assertEquals(mode!=Airflow.FEET_WINDSHIELD,shown.airflowChanging)
            assertEquals(mode!=Airflow.FEET_WINDSHIELD,next)
        }
        assertNull(selection.target)
    }
    @Test fun cancellationAndTimeoutClearOnlyTheRequest() {
        val state=VehicleState.demo().simulate(VehicleAction.SelectAirflow(Airflow.FACE_FEET))
        val selection=AirflowSelection(); selection.start(state.airflow,Airflow.FEET_WINDSHIELD)
        selection.cancel()
        val shown=state.withAirflowRequest(selection.target)
        assertEquals(Airflow.FACE_FEET,shown.airflow); assertFalse(shown.airflowChanging)
        assertNull(shown.requestedAirflow)
    }
    @Test fun partialUnknownFeedbackDoesNotPretendTheRequestedModeIsConfirmed() {
        val shown=VehicleState().withAirflowRequest(Airflow.FEET)
        assertNull(shown.airflow); assertTrue(shown.airflowChanging)
        assertFalse(VehicleState.demo().withAirflowRequest(Airflow.FACE).airflowChanging)
    }
    @Test fun requestsDoNotSummonAPopupBeforeActualClimateFeedbackChanges() {
        val detector=ClimateChangeDetector(); val state=VehicleState.demo()
        detector.baseline(state)
        assertFalse(detector.changed(state.withAirflowRequest(Airflow.FEET_WINDSHIELD)))
        val intermediate=state.simulate(VehicleAction.SelectAirflow(Airflow.FACE_FEET))
        assertTrue(detector.changed(intermediate.withAirflowRequest(Airflow.FEET_WINDSHIELD)))
        assertFalse(detector.changed(intermediate.withAirflowRequest(null)))
    }
}
