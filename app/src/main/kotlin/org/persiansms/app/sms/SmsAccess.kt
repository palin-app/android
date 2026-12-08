package org.persiansms.app.sms

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import org.persiansms.app.R
import org.persiansms.app.data.sms.ScanStatus

internal const val ONBOARDING_MIN_SCAN_PERCENT = 3

internal data class SmsAccess(
    val available: Boolean = false,
    val roleReady: Boolean = false,
    val held: Boolean = false,
    val read: Boolean = false,
    val send: Boolean = false,
    val receive: Boolean = false,
    val contacts: Boolean = false,
    val sims: Boolean = false,
    val notifications: Boolean = false,
) {
    val canSend: Boolean get() = roleReady && held && read && send && receive
    val canFinishOnboardingWithoutScan: Boolean get() = roleReady && !available && !held

    fun canFinishOnboarding(progress: HistoryScanProgress?): Boolean =
        canFinishOnboardingWithoutScan || canSend &&
            (progress?.scan?.status == ScanStatus.COMPLETE || (progress?.percent ?: 0) >= ONBOARDING_MIN_SCAN_PERCENT)

    fun missingSmsPermissions(): Array<String> = buildList {
        if (!read) add(Manifest.permission.READ_SMS)
        if (!send) add(Manifest.permission.SEND_SMS)
        if (!receive) add(Manifest.permission.RECEIVE_SMS)
    }.toTypedArray()
}

internal data class SmsSimIdentity(val id: Int, val slot: Int, val cardId: Int?)

internal data class SmsSim(
    val id: Int, val slot: Int, val name: String, val cardId: Int? = null,
    val carrierName: String? = null, val embedded: Boolean = false,
) {
    val identity: SmsSimIdentity get() = SmsSimIdentity(id, slot, cardId)
}

internal fun List<SmsSim>.verifiedSubscriptions(): Map<Int, SmsSim> =
    groupBy(SmsSim::id).mapNotNull { (id, entries) -> entries.singleOrNull()?.let { id to it } }.toMap()

internal class SmsAccessManager(private val context: Context) {
    private val roleReady = context.resources.getBoolean(R.bool.sms_role_ready)

    fun isDefault(): Boolean {
        if (!roleReady) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_SMS) == true
        } else {
            Telephony.Sms.getDefaultSmsPackage(context) == context.packageName
        }
    }

    fun snapshot(): SmsAccess = SmsAccess(
        available = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.getSystemService(RoleManager::class.java)?.isRoleAvailable(RoleManager.ROLE_SMS) == true
        } else {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
        },
        roleReady = roleReady,
        held = isDefault(),
        read = canReadSms(),
        send = has(Manifest.permission.SEND_SMS),
        receive = has(Manifest.permission.RECEIVE_SMS),
        contacts = canReadContacts(),
        sims = has(Manifest.permission.READ_PHONE_STATE),
        notifications = Build.VERSION.SDK_INT < 33 || has(Manifest.permission.POST_NOTIFICATIONS),
    )

    fun canReadSms(): Boolean = has(Manifest.permission.READ_SMS)

    fun canReadContacts(): Boolean = has(Manifest.permission.READ_CONTACTS)

    fun roleRequest(): Intent? {
        val access = snapshot()
        if (!access.roleReady || !access.available || access.held) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.getSystemService(RoleManager::class.java)?.createRequestRoleIntent(RoleManager.ROLE_SMS)
        } else {
            Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
                .putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, context.packageName)
        }
    }

    fun requireSmsWrite() {
        if (!isDefault() || !has(Manifest.permission.READ_SMS)) throw SecurityException()
    }

    fun requireSmsSend() {
        if (!snapshot().canSend) throw SecurityException()
    }

    fun activeSims(): List<SmsSim> {
        if (!has(Manifest.permission.READ_PHONE_STATE)) return emptyList()
        return context.getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoList.orEmpty()
            .filter { it.subscriptionId >= 0 && it.simSlotIndex >= 0 }
            .map {
                SmsSim(
                    it.subscriptionId,
                    it.simSlotIndex,
                    it.carrierName?.toString().orEmpty().ifBlank { it.displayName?.toString().orEmpty() },
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) it.cardId.takeIf { cardId -> cardId >= 0 } else null,
                    carrierName = it.carrierName?.toString()?.trim()?.takeIf(String::isNotEmpty),
                    embedded = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && it.isEmbedded,
                )
            }
            .sortedWith(compareBy(SmsSim::slot, SmsSim::id))
    }

    fun subscriptionChanges() = callbackFlow {
        val manager = context.getSystemService(SubscriptionManager::class.java)
        if (manager == null) {
            close()
            return@callbackFlow
        }
        val listener = object : SubscriptionManager.OnSubscriptionsChangedListener() {
            override fun onSubscriptionsChanged() {
                trySend(Unit)
            }
        }
        if (Build.VERSION.SDK_INT >= 30) {
            manager.addOnSubscriptionsChangedListener(context.mainExecutor, listener)
        } else {
            manager.addOnSubscriptionsChangedListener(listener)
        }
        awaitClose { manager.removeOnSubscriptionsChangedListener(listener) }
    }.flowOn(Dispatchers.Main.immediate)

    fun resolveSim(selected: Int?): Int? {
        val active = activeSims()
        if (selected != null) return selected.takeIf { id -> active.any { it.id == id } }
        if (active.size == 1) return active.single().id
        val defaultId = SubscriptionManager.getDefaultSmsSubscriptionId()
        return defaultId.takeIf { it >= 0 && (active.isEmpty() || active.any { sim -> sim.id == it }) }
    }

    fun manager(id: Int): SmsManager {
        require(id >= 0)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            requireNotNull(context.getSystemService(SmsManager::class.java)).createForSubscriptionId(id)
        } else {
            SmsManager.getSmsManagerForSubscriptionId(id)
        }
    }

    private fun has(permission: String): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}
