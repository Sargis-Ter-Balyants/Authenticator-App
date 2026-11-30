package com.example.authvault

import android.app.Application
import android.content.Context
import com.example.authvault.vault.DeviceVault
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Singleton

@HiltAndroidApp
class VaultApplication : Application()

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton
    fun vault(@ApplicationContext context: Context) = DeviceVault(context)

    @Provides @Singleton
    fun clock(): Clock = Clock.systemUTC()
}
