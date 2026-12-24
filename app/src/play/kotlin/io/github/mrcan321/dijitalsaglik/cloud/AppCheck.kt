package io.github.mrcan321.dijitalsaglik.cloud

import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory

/**
 * İsteklere "bu, Play'den kurulan gerçek uygulama" kanıtını ekler. Kanıt alınamazsa istek yine gider; onu
 * reddetmeye Firebase konsolundaki zorunlu kılma ayarı karar verir (docs/play.md).
 */
fun installAppCheck() =
    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(PlayIntegrityAppCheckProviderFactory.getInstance())
