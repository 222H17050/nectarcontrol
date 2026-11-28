// SPDX-License-Identifier: GPL-3.0-or-later
package app.nectarlink.android.core

import android.content.Context
import android.os.Build
import app.nectarlink.android.unlock.LinuxUnlockKeys
import app.nectarlink.android.unlock.UnlockKeys
import app.nectarlink.android.unlock.UnlockPrompts
import app.nectarlink.core.CallCommand
import app.nectarlink.core.CallLogEntry
import app.nectarlink.core.Contact
import app.nectarlink.core.FileToSend
import app.nectarlink.core.LinuxUnlockAttempt
import app.nectarlink.core.MediaAction
import app.nectarlink.core.MirrorInputEvent
import app.nectarlink.core.MirrorOptions
import app.nectarlink.core.NotificationFailure
import app.nectarlink.core.PhoneApp
import app.nectarlink.core.PhoneToggleValue
import app.nectarlink.core.PhotoAlbum
import app.nectarlink.core.PhotoItem
import app.nectarlink.core.PhotoThumb
import app.nectarlink.core.Platform
import app.nectarlink.core.PointerPosition
import app.nectarlink.core.PointerScreen
import app.nectarlink.core.SmsAttachment
import app.nectarlink.core.SmsMessage
import app.nectarlink.core.SmsPartData
import app.nectarlink.core.SmsThread
import app.nectarlink.core.StorageFailure
import app.nectarlink.core.StorageEntry
import app.nectarlink.core.StorageReadFile
import app.nectarlink.core.StorageWriteDone
import app.nectarlink.core.TaskNotify
import app.nectarlink.core.UnlockRefusal
import app.nectarlink.core.WebcamOptions

/**
 * The part of [Platform] this build keeps: ringing, USB status and unlocking
 * a paired PC with the owner's biometric. Every other callback remains in the
 * interface (the FFI contract is unchanged) but is a no-op here.
 */
internal class PhonePlatform(
    context: Context,
    private val ringer: Ringer,
    /** Resolves a paired PC's display name by ID. */
    private val nameOf: (String) -> String = { "" },
) : Platform {
    private val context = context.applicationContext

    override fun startRinging() = ringer.startRinging()

    override fun stopRinging() = ringer.stopRinging()

    override fun adbMayBeConnected(): Boolean = app.nectarlink.android.usb.AdbState.mayBeConnected(context)

    // ---- Pairing / connection callbacks ----

    override fun openLink(fromId: String, url: String): Boolean = false

    override fun watchOffered(
        fromId: String,
        player: String,
        title: String?,
        file: app.nectarlink.core.WatchFileOffer?,
    ): Boolean = false

    override fun taskNotify(fromId: String, task: TaskNotify): Boolean = false

    override fun mediaCommand(player: String, action: MediaAction, position: ULong?) = Unit

    // ---- Phone data that is no longer mirrored to PCs ----

    override fun setClipboard(text: String): Boolean = false

    override fun setClipboardPrivate(text: String): Boolean = false

    override fun clearClipboardPrivate(text: String) = Unit

    override fun setClipboardRich(text: String, html: String?, rtf: String?): Boolean = false

    override fun setClipboardImage(mime: String, bytes: ByteArray): Boolean = false

    override fun openPhoto(id: String): FileToSend? = null

    override fun photoAlbums(): List<PhotoAlbum> = emptyList()

    override fun photoList(album: String?, before: Long?, beforeId: String, limit: UInt): List<PhotoItem> =
        emptyList()

    override fun photoDelete(ids: List<String>): UInt = 0u

    override fun photoThumbs(ids: List<String>): List<PhotoThumb> = emptyList()

    override fun callCommand(id: String, command: CallCommand): Boolean = false

    override fun callLog(before: Long?, limit: UInt): List<CallLogEntry> = emptyList()

    override fun callDial(number: String): Boolean = false

    override fun callSims(): List<app.nectarlink.core.CallSim> = emptyList()

    override fun callDialOn(number: String, sim: String): Boolean = false

    override fun contacts(query: String?, offset: UInt, limit: UInt): List<Contact> = emptyList()

    override fun smsThreads(limit: UInt): List<SmsThread> = emptyList()

    override fun smsMessages(thread: String, before: Long?, limit: UInt): List<SmsMessage> = emptyList()

    override fun smsSend(to: List<String>, body: String): Boolean = false

    override fun sendSmsWithAttachments(
        to: List<String>,
        body: String,
        attachments: List<SmsAttachment>,
    ): Boolean = false

    override fun smsSims(): List<app.nectarlink.core.CallSim> = emptyList()

    override fun smsSendOn(
        to: List<String>,
        body: String,
        attachments: List<SmsAttachment>,
        sim: String,
    ): Boolean = false

    override fun smsMarkRead(thread: String): Boolean = false

    override fun smsPart(id: String): SmsPartData? = null

    override fun setPhoneToggle(id: String, value: PhoneToggleValue): Boolean = false

    override fun storageList(path: String): List<StorageEntry> = emptyList()

    override fun storageOpenRead(path: String): StorageReadFile = throw StorageFailure.Unsupported()

    override fun storageWrite(
        path: String,
        stagedPath: String,
        modified: Long?,
    ): StorageWriteDone = throw StorageFailure.Unsupported()

    override fun storageMkdir(path: String) = Unit

    override fun storageRename(from: String, to: String) = Unit

    override fun storageDelete(path: String, confirmed: Boolean) = Unit

    override fun dismissNotification(key: String) = throw NotificationFailure.Unsupported()

    override fun runNotificationAction(key: String, action: String, reply: String?) =
        throw NotificationFailure.Unsupported()

    override fun diagFacts(): app.nectarlink.core.ReportDevice? = null

    override fun appUninstallRequested(pcId: String, pkg: String): Boolean = false

    // ---- Phone screen, camera and microphone are not offered to PCs ----

    override fun mirrorRequested(pcId: String, options: MirrorOptions): Boolean = false

    override fun mirrorPowerRequested(pcId: String, stayAwake: Boolean, screenOff: Boolean) = Unit

    override fun mirrorSoundRequested(pcId: String, on: Boolean) = Unit

    override fun mirrorVolumeChanged(pcId: String, level: UByte) = Unit

    override fun mirrorRotateRequested(pcId: String, landscape: Boolean) = Unit

    override fun mirrorStopRequested(pcId: String, session: UInt) = Unit

    override fun mirrorKeyframeRequested(pcId: String, session: UInt) = Unit

    override fun mirrorResizeRequested(pcId: String, session: UInt, width: UInt, height: UInt, zoom: UInt) = Unit

    override fun pointerEnter(pcId: String, edge: String, y: Float): PointerScreen? = null

    override fun pointerMove(pcId: String, dx: Int, dy: Int, buttons: UByte, wheel: Byte) = Unit

    override fun pointerWhere(pcId: String): PointerPosition? = null

    override fun pointerLeave(pcId: String) = Unit

    override fun deviceInput(peer: String, input: app.nectarlink.core.DeviceInput): Boolean = false

    override fun mirrorInput(pcId: String, session: UInt, requested: MirrorInputEvent) = Unit

    override fun webcamRequested(pcId: String, options: WebcamOptions): Boolean = false

    override fun webcamStopRequested(pcId: String) = Unit

    override fun webcamKeyframeRequested(pcId: String) = Unit

    override fun micRequested(pcId: String): Boolean = false

    override fun micStopRequested(pcId: String) = Unit

    override fun callAudioRequested(pcId: String, callId: String): Boolean = false

    override fun callAudioStopRequested(pcId: String) = Unit

    override fun cameraCaptureRequested(pcId: String, requestId: String, mode: String): Boolean = false

    override fun cameraCaptureCancelled(pcId: String, requestId: String) = Unit

    override fun phoneApps(): List<PhoneApp> = emptyList()

    // ---- Unlock the PC with this phone (ADR 0009) ----

    override fun unlockWrap(pc: String, pcName: String, userName: String, user: String, key: ByteArray): ByteArray {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !UnlockKeys.supported(context)) {
            throw UnlockRefusal.Unsupported()
        }
        val cipher = runCatching { UnlockKeys.newWrapCipher(pc, user) }.getOrElse { throw UnlockRefusal.Unsupported() }
        val authorized = UnlockPrompts.ask(context, pcName, userName, enroll = true, cipher, ENROLL_WAIT_MS)
        if (authorized == null) {
            UnlockKeys.forget(pc, user)
            throw UnlockRefusal.Declined()
        }
        return runCatching { UnlockKeys.wrapped(authorized, authorized.doFinal(key)) }
            .getOrElse { throw UnlockRefusal.Declined() }
    }

    override fun unlockUnwrap(pc: String, pcName: String, userName: String, user: String, wrapped: ByteArray): ByteArray {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) throw UnlockRefusal.Unsupported()
        val cipher = try {
            UnlockKeys.unwrapCipher(pc, user, wrapped)
        } catch (_: UnlockKeys.KeyGone) {
            throw UnlockRefusal.KeyGone()
        }
        val authorized = UnlockPrompts.ask(context, pcName, userName, enroll = false, cipher, UNLOCK_WAIT_MS)
            ?: throw UnlockRefusal.Declined()
        return runCatching { authorized.doFinal(UnlockKeys.ciphertext(wrapped)) }
            .getOrElse { throw UnlockRefusal.KeyGone() }
    }

    override fun unlockForget(pc: String, user: String?) = UnlockKeys.forget(pc, user)

    override fun linuxUnlockEnroll(
        pc: String,
        pcName: String,
        userName: String,
        uid: UInt,
        timeoutMs: ULong,
        attempt: LinuxUnlockAttempt,
    ): ByteArray {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !UnlockKeys.supported(context)) {
            throw UnlockRefusal.Unsupported()
        }
        val waitMs = timeoutMs.coerceAtMost(ENROLL_WAIT_MS.toULong()).toLong()
        return LinuxUnlockKeys.enroll(context, pc, pcName, userName, uid, waitMs, attempt)
    }

    override fun linuxUnlockSign(pc: String, uid: UInt, transcript: ByteArray, attempt: LinuxUnlockAttempt): ByteArray {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) throw UnlockRefusal.Unsupported()
        return LinuxUnlockKeys.sign(context, pc, uid, transcript, UNLOCK_WAIT_MS, attempt)
    }

    override fun linuxUnlockForget(pc: String, uid: UInt?) = LinuxUnlockKeys.forget(context, pc, uid)

    companion object {
        private const val ENROLL_WAIT_MS = 85_000L
        private const val UNLOCK_WAIT_MS = 28_000L

        /** Kept for other components that used to report refused input. */
        @Volatile var lastMirrorInput: Pair<String, UInt>? = null
    }
}
