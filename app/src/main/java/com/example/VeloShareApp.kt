package com.example

import android.app.Application
import com.example.data.SettingsRepository
import com.example.data.TransferRepository
import com.example.data.VaultRepository
import com.example.data.VeloShareDatabase

class VeloShareApp : Application() {
    lateinit var database: VeloShareDatabase
        private set

    lateinit var transferRepository: TransferRepository
        private set

    lateinit var vaultRepository: VaultRepository
        private set

    lateinit var settingsRepository: SettingsRepository
        private set

    override fun onCreate() {
        super.onCreate()
        database = VeloShareDatabase.getInstance(this)
        transferRepository = TransferRepository(database.transferDao())
        vaultRepository = VaultRepository(database.vaultDao())
        settingsRepository = SettingsRepository(this)
    }
}
