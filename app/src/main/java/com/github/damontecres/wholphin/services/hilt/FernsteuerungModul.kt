package com.github.damontecres.wholphin.services.hilt

// chillfin: own file, not from Wholphin. Provides the wrapped websocket connections for the SDK
// and for FernsteuerungsVerbindung (fix after the review of step 2.6).

import com.github.damontecres.wholphin.services.ServerTrennungMeldenFabrik
import com.github.damontecres.wholphin.util.CoroutineContextApiClientFactory
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object FernsteuerungModul {
    @Provides
    @Singleton
    fun serverTrennungMeldenFabrik(okHttpFactory: CoroutineContextApiClientFactory) = ServerTrennungMeldenFabrik(innen = okHttpFactory)
}
