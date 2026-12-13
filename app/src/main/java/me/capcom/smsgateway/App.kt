package me.capcom.smsgateway

import android.app.Application
import com.google.firebase.firestore.FirebaseFirestore
import me.capcom.smsgateway.data.AppDatabase
import me.capcom.smsgateway.modules.events.EventBus
import me.capcom.smsgateway.modules.firebase.FirestoreSyncRepository
import me.capcom.smsgateway.modules.logs.LogsService
import me.capcom.smsgateway.modules.messages.SmsService
import me.capcom.smsgateway.modules.notifications.NotificationsService
import me.capcom.smsgateway.modules.orchestrator.OrchestratorService
import me.capcom.smsgateway.modules.settings.SettingsHelper
import me.capcom.smsgateway.modules.webhooks.WebhookService
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.dsl.module

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@App)
            modules(appModule)
        }
        get<NotificationsService>().createChannels()
    }

    private val appModule = module {
        single { AppDatabase.create(get()) }
        single { get<AppDatabase>().messageDao() }
        single { get<AppDatabase>().webhookDao() }
        single { get<AppDatabase>().logDao() }
        single { SettingsHelper(get()) }
        single { EventBus() }
        single { NotificationsService(get()) }
        single { LogsService(get()) }
        single {
            val context: android.content.Context = get()
            FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
        }
        single { FirestoreSyncRepository(get<FirebaseFirestore>()) }
        single { WebhookService(get(), get(), get(), get()) }
        single { SmsService(get(), get(), get(), get(), get(), get(), get()) }
        single { OrchestratorService(get(), get(), get()) }
    }
}
