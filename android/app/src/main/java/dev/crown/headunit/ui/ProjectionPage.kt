package dev.crown.headunit.ui

import dev.crown.headunit.EmulatorPreview
import dev.crown.headunit.navigation.Page
import dev.crown.headunit.projection.AutoPairingReadiness
import dev.crown.headunit.projection.ProjectionFailure
import dev.crown.headunit.projection.ProjectionPhase
import dev.crown.headunit.projection.ProjectionPhoneFeedback
import dev.crown.headunit.projection.ProjectionState
import dev.crown.headunit.projection.ProjectionTransport

/**
 * Full-width phone projection above the climate strip. Emulator previews read the launch intent:
 * preview-projection-phase, preview-auto-pairing, preview-phone-capability and preview-connecting pick
 * the projection state to show; without them a connected preview stand-in is shown.
 */
class ProjectionPage(host:PageHost):CrownPage(host,Page.PROJECTION) {
    override fun build() {
        val intent=activity.intent
        val preview=EmulatorPreview.enabled
        val previewPhase=if(preview) intent.getStringExtra("preview-projection-phase")?.let { value -> runCatching { ProjectionPhase.valueOf(value) }.getOrNull() } else null
        val previewNotice=if(preview && intent.getBooleanExtra("preview-auto-pairing",false)) AutoPairingReadiness.SETUP
            else if(preview && intent.hasExtra("preview-phone-capability")) ProjectionPhoneFeedback.fromCapability(intent.getIntExtra("preview-phone-capability",1))?.message else null
        val view=if(preview && previewNotice==null && (previewPhase==ProjectionPhase.CONNECTED || (previewPhase==null && !intent.getBooleanExtra("preview-connecting",false)))) ProjectionPreviewView(activity) { host.navigate(Page.HOME) }
            else ProjectionHostView(activity,preview=preview).apply {
                if(previewPhase!=null) renderState(ProjectionState(1,
                    if(intent.getBooleanExtra("preview-auto-pairing",false)) ProjectionTransport.AUTO_USB else ProjectionTransport.CARPLAY_WIFI,previewPhase,
                    if(previewPhase==ProjectionPhase.FAILED) ProjectionFailure(ProjectionPhase.NEGOTIATING,"Phone did not respond") else null,
                    phoneMessage=previewNotice))
            }
        surface.place(view,0,0,1280,632)
    }
}
