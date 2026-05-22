package dev.baechka.hcgateway

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.baechka.hcgateway.di.AppModule
import dev.baechka.hcgateway.notification.NotificationHelper
import dev.baechka.hcgateway.ui.navigation.AppNavigation
import dev.baechka.hcgateway.ui.theme.HCGatewayTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Создаём канал уведомлений (безопасно вызывать многократно)
        NotificationHelper.createChannel(applicationContext)

        // Показываем постоянное уведомление если автосинх включён
        val syncPrefs = AppModule.provideSyncPreferences(applicationContext)
        if (syncPrefs.isAutoSyncEnabled()) {
            NotificationHelper.show(applicationContext)
        }

        setContent {
            HCGatewayTheme {
                AppNavigation()
            }
        }
    }
}