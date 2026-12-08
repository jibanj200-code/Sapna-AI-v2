package com.example.live

import android.util.Log
import com.example.control.SapnaPhoneControlExecutor
import com.google.firebase.ai.type.FunctionCallPart
import com.google.firebase.ai.type.FunctionDeclaration
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.Tool
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Gemini Live function declarations and runtime dispatcher for hands-free phone controls,
 * app launching, and Find My Device actions.
 */
object SapnaPhoneTools {

    private const val TAG = "SapnaPhoneTools"

    private val rememberInBrainDecl = FunctionDeclaration(
        name = "remember_in_brain",
        description = "Learn and save, update, or forget personal details, preferences, habits, names, relationships, or custom instructions taught by the user while talking so Sapna remembers them across all future conversations.",
        parameters = mapOf(
            "memory_note" to Schema.string("Short clear fact or preference to remember (e.g. 'User name is Aarav', 'Loves ginger tea', 'Prefers romantic caring tone', 'Birthday is 14 May')."),
            "action" to Schema.enumeration(
                values = listOf("add", "remove", "clear_all"),
                description = "add to learn/save a new detail, remove to forget one matching detail, clear_all only if explicitly asked to erase everything.",
            ),
        ),
        optionalParameters = emptyList(),
    )

    private val findMyPhoneDecl = FunctionDeclaration(
        name = "find_my_phone",
        description = "Automatically start or stop all Find My Phone helpers in one command: blinking flashlight, front and back alternating live camera vision, and rhythmic alert chimes so Sapna can talk to the user and guide them straight to their mobile.",
        parameters = mapOf(
            "action" to Schema.enumeration(
                values = listOf("start", "stop"),
                description = "start to automatically activate flashlight blinking, front+back cameras, and alert chimes; stop to turn them all off.",
            ),
        ),
        optionalParameters = emptyList(),
    )

    private val openAppDecl = FunctionDeclaration(
        name = "open_app",
        description = "Open an installed Android app on the user's phone by its name (for example WhatsApp, YouTube, Chrome, Instagram, Camera, Settings, Maps, Gmail, Phone, Messages, Spotify, Clock, Calculator).",
        parameters = mapOf(
            "app_name" to Schema.string("Name of the app the user wants to open."),
        ),
        optionalParameters = emptyList(),
    )

    private val controlFlashlightDecl = FunctionDeclaration(
        name = "control_flashlight",
        description = "Turn the phone rear flashlight on, turn it off, or blink repeatedly to help the user find their mobile.",
        parameters = mapOf(
            "mode" to Schema.enumeration(
                values = listOf("on", "off", "blink"),
                description = "Flashlight mode: on, off, or blink.",
            ),
            "duration_seconds" to Schema.integer(
                description = "Optional duration in seconds before blinking or torch turns off automatically (default 30s for blink).",
            ),
        ),
        optionalParameters = listOf("duration_seconds"),
    )

    private val controlFindCameraDecl = FunctionDeclaration(
        name = "control_find_camera",
        description = "Start, switch, or stop live camera frames (back camera, front camera, or cycling both front and back) so Sapna can see surroundings on all sides and describe where the phone is.",
        parameters = mapOf(
            "mode" to Schema.enumeration(
                values = listOf("back", "front", "both", "off"),
                description = "Camera side to view: back, front, both (alternates front and back), or off.",
            ),
        ),
        optionalParameters = emptyList(),
    )

    private val findPhoneRingDecl = FunctionDeclaration(
        name = "find_phone_ring",
        description = "Start or stop a loud alert ringtone on the phone so the user can hear and locate their misplaced mobile.",
        parameters = mapOf(
            "action" to Schema.enumeration(
                values = listOf("start", "stop"),
                description = "Whether to start or stop the alert ringtone.",
            ),
            "duration_seconds" to Schema.integer(
                description = "Optional duration in seconds before ringing stops automatically.",
            ),
        ),
        optionalParameters = listOf("duration_seconds"),
    )

    private val controlPhoneSettingDecl = FunctionDeclaration(
        name = "control_phone_setting",
        description = "Execute a quick phone or media control command such as volume changes, media playback, Wi-Fi/Bluetooth/Volume panels, Settings, Go Home, or stopping screen share or find tools.",
        parameters = mapOf(
            "action" to Schema.enumeration(
                values = listOf(
                    "volume_up",
                    "volume_down",
                    "mute_media",
                    "unmute_media",
                    "max_ring_volume",
                    "media_play_pause",
                    "media_next",
                    "media_previous",
                    "wifi_panel",
                    "bluetooth_panel",
                    "volume_panel",
                    "settings",
                    "go_home",
                    "stop_screen_share",
                    "stop_all_find",
                ),
                description = "Quick control action to run on the user's phone.",
            ),
        ),
        optionalParameters = emptyList(),
    )

    val tools: List<Tool> = listOf(
        Tool.functionDeclarations(
            listOf(
                rememberInBrainDecl,
                findMyPhoneDecl,
                openAppDecl,
                controlFlashlightDecl,
                controlFindCameraDecl,
                findPhoneRingDecl,
                controlPhoneSettingDecl,
            )
        )
    )

    fun executeCall(
        executor: SapnaPhoneControlExecutor,
        onLearnToBrain: ((note: String, action: String) -> SapnaPhoneControlExecutor.ActionResult)?,
        call: FunctionCallPart,
    ): FunctionResponsePart {
        val result = try {
            when (call.name) {
                "remember_in_brain" -> {
                    val note = call.args["memory_note"]?.jsonPrimitive?.content.orEmpty()
                    val action = call.args["action"]?.jsonPrimitive?.content ?: "add"
                    onLearnToBrain?.invoke(note, action)
                        ?: SapnaPhoneControlExecutor.ActionResult("unavailable", "Brain storage is unavailable right now.")
                }

                "find_my_phone" -> {
                    val action = call.args["action"]?.jsonPrimitive?.content.orEmpty()
                    executor.findMyPhone(action)
                }

                "open_app" -> {
                    val appName = call.args["app_name"]?.jsonPrimitive?.content.orEmpty()
                    executor.openApp(appName)
                }

                "control_flashlight" -> {
                    val mode = call.args["mode"]?.jsonPrimitive?.content.orEmpty()
                    val duration = call.args["duration_seconds"]?.jsonPrimitive?.intOrNull
                    executor.controlFlashlight(mode, duration)
                }

                "control_find_camera" -> {
                    val mode = call.args["mode"]?.jsonPrimitive?.content.orEmpty()
                    executor.controlFindCamera(mode)
                }

                "find_phone_ring" -> {
                    val action = call.args["action"]?.jsonPrimitive?.content.orEmpty()
                    val duration = call.args["duration_seconds"]?.jsonPrimitive?.intOrNull
                    executor.findPhoneRing(action, duration)
                }

                "control_phone_setting" -> {
                    val action = call.args["action"]?.jsonPrimitive?.content.orEmpty()
                    executor.controlPhoneSetting(action)
                }

                else -> SapnaPhoneControlExecutor.ActionResult(
                    status = "unknown_tool",
                    detail = "Unknown function: ${call.name}",
                )
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Error executing tool ${call.name}", t)
            SapnaPhoneControlExecutor.ActionResult(
                status = "error",
                detail = t.localizedMessage ?: "Tool execution failed.",
            )
        }

        val payload = buildJsonObject {
            put("status", JsonPrimitive(result.status))
            put("detail", JsonPrimitive(result.detail))
        }
        return FunctionResponsePart(
            name = call.name,
            response = payload,
            id = call.id,
        )
    }
}
