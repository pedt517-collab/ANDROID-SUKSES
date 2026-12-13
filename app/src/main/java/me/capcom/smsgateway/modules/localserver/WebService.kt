package me.capcom.smsgateway.modules.localserver

import android.app.Service
import android.content.Intent
import android.os.IBinder
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.gson.gson
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.UserIdPrincipal
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.basic
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.netty.NettyApplicationEngine
import io.ktor.server.plugins.compression.Compression
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import me.capcom.smsgateway.R
import me.capcom.smsgateway.data.dao.MessageDao
import me.capcom.smsgateway.modules.events.EventBus
import me.capcom.smsgateway.modules.logs.LogsService
import me.capcom.smsgateway.modules.messages.SmsService
import me.capcom.smsgateway.modules.notifications.NotificationsService
import me.capcom.smsgateway.modules.settings.SettingsHelper
import me.capcom.smsgateway.modules.webhooks.WebhookService
import org.koin.android.ext.android.inject
import java.net.Inet4Address
import java.net.NetworkInterface

class WebService : Service() {
    private val settings: SettingsHelper by inject()
    private val notifications: NotificationsService by inject()
    private val eventBus: EventBus by inject()
    private val messageDao: MessageDao by inject()
    private val smsService: SmsService by inject()
    private val webhookService: WebhookService by inject()
    private val logsService: LogsService by inject()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var server: NettyApplicationEngine? = null

    data class TextMessagePayload(val text: String? = null)
    data class PostMessageRequest(
        val id: String? = null,
        val message: String? = null,
        val textMessage: TextMessagePayload? = null,
        val phoneNumbers: List<String> = emptyList(),
        val simNumber: Int? = null
    )

    data class RegisterWebhookRequest(
        val id: String? = null,
        val url: String = "",
        val event: String = ""
    )

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notifications.createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val port = settings.localServerPort
        val notification = notifications.buildForegroundNotification(
            NotificationsService.CHANNEL_GATEWAY,
            getString(R.string.notification_gateway_title),
            getString(R.string.notification_gateway_text, port)
        )
        startForeground(NotificationsService.NOTIFICATION_ID_WEB, notification)

        if (server == null) {
            scope.launch {
                startServer(port)
            }
        }
        return START_STICKY
    }

    private fun startServer(port: Int) {
        try {
            val engine = embeddedServer(Netty, port = port) {
                install(Compression)
                install(ContentNegotiation) {
                    gson()
                }
                install(StatusPages) {
                    exception<Throwable> { call, cause ->
                        call.respond(
                            HttpStatusCode.InternalServerError,
                            mapOf("message" to (cause.message ?: "Internal server error"))
                        )
                    }
                }
                install(Authentication) {
                    basic("auth-basic") {
                        realm = "SMS Gateway"
                        validate { credentials ->
                            if (credentials.name == settings.localServerUsername &&
                                credentials.password == settings.localServerPassword
                            ) {
                                UserIdPrincipal(credentials.name)
                            } else {
                                null
                            }
                        }
                    }
                }
                routing {
                    get("/") {
                        call.respond(mapOf("status" to "ok", "deviceId" to settings.deviceId))
                    }
                    get("/health") {
                        call.respond(
                            mapOf(
                                "status" to "pass",
                                "version" to "1.0.0",
                                "releaseId" to 1
                            )
                        )
                    }
                    get("/docs") {
                        call.respondText(DOCS_HTML, ContentType.Text.Html)
                    }

                    authenticate("auth-basic") {
                        get("/device") {
                            call.respond(
                                mapOf(
                                    "id" to settings.deviceId,
                                    "name" to android.os.Build.MODEL
                                )
                            )
                        }

                        get("/message") {
                            call.respond(messageDao.getRecent())
                        }

                        get("/message/{id}") {
                            val id = call.parameters["id"]
                            val msg = id?.let { messageDao.getById(it) }
                            if (msg == null) {
                                call.respond(HttpStatusCode.NotFound, mapOf("message" to "Not found"))
                            } else {
                                call.respond(msg)
                            }
                        }

                        post("/message") {
                            val req = call.receive<PostMessageRequest>()
                            val text = req.textMessage?.text ?: req.message
                            if (text.isNullOrBlank() || req.phoneNumbers.isEmpty()) {
                                call.respond(
                                    HttpStatusCode.BadRequest,
                                    mapOf("message" to "textMessage.text and phoneNumbers are required")
                                )
                                return@post
                            }
                            val created = req.phoneNumbers.distinct().map { phone ->
                                smsService.enqueueMessage(
                                    id = if (req.phoneNumbers.size == 1) req.id else null,
                                    phoneNumber = phone,
                                    text = text,
                                    simNumber = req.simNumber,
                                    source = "local"
                                )
                            }
                            call.respond(
                                HttpStatusCode.Accepted,
                                if (created.size == 1) created.first() else mapOf("messages" to created)
                            )
                        }

                        delete("/message/{id}") {
                            val id = call.parameters["id"]
                            val cancelled = id?.let { smsService.cancelMessage(it) }
                            if (cancelled == null) {
                                call.respond(HttpStatusCode.NotFound, mapOf("message" to "Not found"))
                            } else {
                                call.respond(cancelled)
                            }
                        }

                        get("/webhooks") {
                            call.respond(webhookService.list())
                        }

                        post("/webhooks") {
                            val req = call.receive<RegisterWebhookRequest>()
                            if (req.url.isBlank() || req.event.isBlank()) {
                                call.respond(
                                    HttpStatusCode.BadRequest,
                                    mapOf("message" to "url and event are required")
                                )
                                return@post
                            }
                            val hook = webhookService.register(req.id, req.url, req.event)
                            call.respond(HttpStatusCode.Created, hook)
                        }

                        delete("/webhooks/{id}") {
                            val id = call.parameters["id"] ?: ""
                            if (webhookService.unregister(id)) {
                                call.respond(HttpStatusCode.NoContent)
                            } else {
                                call.respond(HttpStatusCode.NotFound, mapOf("message" to "Not found"))
                            }
                        }

                        get("/logs") {
                            call.respond(logsService.getRecent())
                        }
                    }
                }
            }
            engine.start(wait = false)
            server = engine
            eventBus.setLocalServerRunning(true)
            logsService.log("localserver", "INFO", "Local server started on port $port")
        } catch (t: Throwable) {
            eventBus.setLocalServerRunning(false)
            logsService.log("localserver", "ERROR", "Failed to start local server: ${t.message}")
        }
    }

    override fun onDestroy() {
        eventBus.setLocalServerRunning(false)
        server?.stop(300, 1000)
        server = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        fun getLocalIpAddress(): String? {
            return runCatching {
                NetworkInterface.getNetworkInterfaces()?.toList()
                    ?.flatMap { it.inetAddresses.toList() }
                    ?.firstOrNull { !it.isLoopbackAddress && it is Inet4Address }
                    ?.hostAddress
            }.getOrNull()
        }

        private const val DOCS_HTML = """
            <!DOCTYPE html>
            <html>
            <head><title>SMS Gateway API Docs</title></head>
            <body style="font-family: sans-serif; max-width: 720px; margin: 24px auto; padding: 0 16px;">
              <h1>SMS Gateway Local API</h1>
              <ul>
                <li><code>GET /health</code> — Health status</li>
                <li><code>GET /device</code> — Device info (Basic Auth)</li>
                <li><code>GET /message</code> — Recent messages (Basic Auth)</li>
                <li><code>POST /message</code> — Send SMS (Basic Auth)</li>
                <li><code>DELETE /message/{id}</code> — Cancel pending SMS (Basic Auth)</li>
                <li><code>GET /webhooks</code>, <code>POST /webhooks</code>, <code>DELETE /webhooks/{id}</code> — Manage webhooks</li>
                <li><code>GET /logs</code> — Recent logs (Basic Auth)</li>
              </ul>
            </body>
            </html>
        """
    }
}
