package com.dietoptimizer.android.di

import android.content.Context
import com.dietoptimizer.android.BuildConfig
import com.dietoptimizer.android.data.local.CalculatorPrefs
import com.dietoptimizer.android.data.local.TokenStore
import com.dietoptimizer.android.data.remote.AuthInterceptor
import com.dietoptimizer.android.data.remote.DietApiService
import com.dietoptimizer.android.data.remote.TokenAuthenticator
import com.dietoptimizer.android.data.repository.DietRepository
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import kotlinx.coroutines.flow.MutableSharedFlow
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {

    val tokenStore: TokenStore = TokenStore(context.applicationContext)
    val calculatorPrefs: CalculatorPrefs = CalculatorPrefs(context.applicationContext)

    val gson: Gson = GsonBuilder()
        .setLenient()
        .create()

    private val sessionExpiredEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private fun createLoggingInterceptor(): HttpLoggingInterceptor = HttpLoggingInterceptor().apply {
        level = if (BuildConfig.DEBUG) {
            HttpLoggingInterceptor.Level.BODY
        } else {
            HttpLoggingInterceptor.Level.NONE
        }
    }

    // Separate bare client without AuthInterceptor / TokenAuthenticator to prevent refresh recursion
    private val bareOkHttpClient: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(createLoggingInterceptor())
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val refreshApiService: DietApiService = Retrofit.Builder()
        .baseUrl(BuildConfig.BASE_URL)
        .client(bareOkHttpClient)
        .addConverterFactory(GsonConverterFactory.create(gson))
        .build()
        .create(DietApiService::class.java)

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(AuthInterceptor(tokenStore))
        .authenticator(
            TokenAuthenticator(
                tokenStore = tokenStore,
                refreshApi = refreshApiService,
                onSessionExpired = { sessionExpiredEvents.tryEmit(Unit) }
            )
        )
        .addInterceptor(createLoggingInterceptor())
        .connectTimeout(15, TimeUnit.SECONDS)
        // Генерація: синхронізація цін до 10 с + решатель до 28 с (+ діагностика INFEASIBLE);
        // «Оновити ціни» може ще й перерахувати меню — тому із запасом
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val retrofit: Retrofit = Retrofit.Builder()
        .baseUrl(BuildConfig.BASE_URL)
        .client(okHttpClient)
        .addConverterFactory(GsonConverterFactory.create(gson))
        .build()

    val apiService: DietApiService = retrofit.create(DietApiService::class.java)

    val repository: DietRepository = DietRepository(
        appContext = context.applicationContext,
        api = apiService,
        tokenStore = tokenStore,
        calculatorPrefs = calculatorPrefs,
        gson = gson,
        sessionExpiredFlow = sessionExpiredEvents
    )
}
