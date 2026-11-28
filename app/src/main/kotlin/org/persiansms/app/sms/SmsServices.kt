package org.persiansms.app.sms

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import org.persiansms.app.data.sms.SmsMetadataDatabase

internal class SmsServices private constructor(context: Context) {
    val access = SmsAccessManager(context)
    val metadata = SmsMetadataDatabase.open(context).metadata()
    val provider = SmsProvider(context)
    val notifications = SmsNotifications(context)
    val transport = SmsTransport(context, access, provider, metadata, notifications)
    val mms = MmsInbox(context, access, metadata, notifications)
    val contacts = SmsContacts(context)
    val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val roleChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    companion object {
        @Volatile private var instance: SmsServices? = null

        fun get(context: Context): SmsServices = instance ?: synchronized(this) {
            instance ?: SmsServices(context.applicationContext).also { instance = it }
        }
    }
}
