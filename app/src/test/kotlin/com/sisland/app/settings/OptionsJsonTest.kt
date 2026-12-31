package com.sisland.app.settings

import com.sisland.app.geometry.Calibration
import com.sisland.app.geometry.MotionFlow
import com.sisland.app.geometry.MotionSettings
import com.sisland.app.state.DEFAULT_DOCK_TRANSPARENCY
import com.sisland.app.state.Options
import com.sisland.app.state.StatusInk
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OptionsJsonTest {
    @Test fun anOldBackupSwitchesToLensIdleWithoutLosingManualCalibration() {
        val previous="""{"preset":"LARGE","transparent":false,"fullscreen":true,"blocked":["test.hidden"],"statusStrip":true,"ink":"WHITE"}"""
        val backup=JSONObject().put("options",previous).put("profile_0_1440_3120_560",
            "0,0,100,100,100,100,10,160,0,42,4,100,100,0,35,36,37")
        val options=OptionsJson.decode(backup.getString("options"))
        assertTrue(options.transparent)
        assertFalse(options.nativeIconsHidden)
        val migrated=OptionsJson.decode("""{"transparent":false,"torchShortcut":true}""")
        assertTrue(migrated.transparent && !migrated.torchShortcut)
        assertTrue(options.fullscreen && options.cleanStatus)
        assertEquals(setOf("test.hidden"),options.blocked)
        assertEquals(StatusInk.WHITE,options.ink)
        assertEquals(DEFAULT_DOCK_TRANSPARENCY,options.dockTransparency)
        val calibration=Calibration.decode(backup.getString("profile_0_1440_3120_560"))!!
        assertEquals(listOf(35,36,37),listOf(calibration.idleTopPx,calibration.activeTopPx,calibration.expandedTopPx))
    }

    @Test fun dockSettingRoundTripsWithoutChangingOtherKeys() {
        val options=Options(dockTransparency=78,transparent=false,showLocked=false,carrier=true,eventMs=6500,
            nativeIconsHidden=true,torchShortcut=true)
        val raw=OptionsJson.encode(options)
        val fields=JSONObject(raw)
        assertTrue(fields.has("transparent") && fields.has("showLocked") && fields.has("carrier"))
        assertEquals(options,OptionsJson.decode(raw))
        assertEquals(100,OptionsJson.decode("""{"dockTransparency":200}""").dockTransparency)
        assertEquals(0,OptionsJson.decode("""{"dockTransparency":-8}""").dockTransparency)
        assertTrue(OptionsJson.decode(null).transparent)
    }

    @Test fun oldScreenMaskIsIgnoredEvenWhenEnabledInABackup() {
        val migrated=OptionsJson.decode("""{"hideNowBar":true,"nativeIconsHidden":true,"dockTransparency":78}""")
        assertTrue(migrated.nativeIconsHidden)
        assertEquals(78,migrated.dockTransparency)
        assertFalse(JSONObject(OptionsJson.encode(migrated)).has("hideNowBar"))
    }

    @Test fun individualSpeedsAndFlowSurviveBackupAndRestore() {
        val motion=MotionSettings(540,690,MotionFlow.SPRING)
        val options=Options(motion=motion,preset=com.sisland.app.state.Preset.PRO18)
        assertEquals(options,OptionsJson.decode(OptionsJson.encode(options)))
        assertEquals(MotionSettings(),OptionsJson.decode("{}").motion)
        val bounded=OptionsJson.decode("""{"motionOpenMs":70,"motionCloseMs":1300,"motionFlow":"UNKNOWN"}""")
        assertEquals(MotionSettings(180,720),bounded.motion)
    }
}
