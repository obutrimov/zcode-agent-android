package ru.obutrimov.zcodeagent.service

/** Замок процессора держится, только пока сервис передний и настройка включена. */
fun shouldHoldWakeLock(serviceForeground: Boolean, settingEnabled: Boolean): Boolean =
    serviceForeground && settingEnabled
