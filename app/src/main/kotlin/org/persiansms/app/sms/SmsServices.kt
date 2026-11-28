package org.persiansms.app.sms

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.sync.Mutex
import org.persiansms.app.data.sms.SmsMetadataDatabase

internal class SmsServices private constructor(context: Context) {
    val access = SmsAccessManager(context)
    private val database = SmsMetadataDatabase.open(context)
    private val classificationLock = Mutex()
    val metadata = database.metadata()
    val provider = SmsProvider(context)
    val notifications = SmsNotifications(context)
    val transport = SmsTransport(context, access, provider, metadata, notifications, classificationLock)
    val mms = MmsInbox(context, access, metadata, notifications)
    val contacts = SmsContacts(context)
    val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val classification = ClassificationRepository(database, access, provider, classificationLock, background)
    val roleChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    companion object {
        @Volatile private var instance: SmsServices? = null

        fun get(context: Context): SmsServices = instance ?: synchronized(this) {
            instance ?: SmsServices(context.applicationContext).also { instance = it }
        }
    }
}
