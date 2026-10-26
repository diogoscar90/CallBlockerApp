package com.callblockerapp

import android.app.Application
import com.callblockerapp.bridge.CallBlockerPackage
import com.callblockerapp.notify.Notifier
import com.facebook.react.PackageList
import com.facebook.react.ReactApplication
import com.facebook.react.ReactHost
import com.facebook.react.ReactNativeApplicationEntryPoint.loadReactNative
import com.facebook.react.ReactNativeHost
import com.facebook.react.ReactPackage
import com.facebook.react.defaults.DefaultReactHost.getDefaultReactHost
import com.facebook.react.defaults.DefaultReactNativeHost

class MainApplication : Application(), ReactApplication {

  override val reactNativeHost: ReactNativeHost =
      object : DefaultReactNativeHost(this) {
        override fun getPackages(): List<ReactPackage> =
            PackageList(this).packages.apply {
              add(CallBlockerPackage())
            }

        override fun getJSMainModuleName(): String = "index"

        override fun getUseDeveloperSupport(): Boolean = BuildConfig.DEBUG

        override val isNewArchEnabled: Boolean = BuildConfig.IS_NEW_ARCHITECTURE_ENABLED
        override val isHermesEnabled: Boolean = BuildConfig.IS_HERMES_ENABLED
      }

  override val reactHost: ReactHost
    get() = getDefaultReactHost(applicationContext, reactNativeHost)

  override fun onCreate() {
    super.onCreate()

    // Este processo tambem e onde o CallScreeningService roda quando o sistema
    // acorda o app para uma chamada, com o React Native nunca chegando a ser
    // usado. `loadReactNative` custa pouco (inicializa o SoLoader; nao carrega o
    // bundle, que so e lido quando a Activity sobe), entao nao vale separar
    // processos -- fazer isso daria a cada processo uma copia propria dos
    // SharedPreferences, que nao sao seguros entre processos, e o indice de
    // contatos ficaria defasado.
    loadReactNative(this)

    // O canal precisa existir antes da primeira chamada filtrada, que pode
    // acontecer sem o usuario ter aberto o app desde a instalacao.
    Notifier.ensureChannel(this)
  }
}
