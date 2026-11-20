package com.dietoptimizer.android.di

import android.content.Context
import com.dietoptimizer.android.BuildConfig
import com.dietoptimizer.android.data.local.TokenStore
import com.dietoptimizer.android.data.remote.AuthInterceptor
import com.dietoptimizer.android.data.remote.DietApiService
import com.dietoptimizer.android.data.repository.DietRepository
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {

    val tokenStore: TokenStore = TokenStore(context.applicationContext)

    val gson: Gson = GsonBuilder()
        .setLenient()
        .create()

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(AuthInterceptor(tokenStore))
        .addInterceptor(
            HttpLoggingInterceptor().apply {
                level = if (BuildConfig.DEBUG) {
                    HttpLoggingInterceptor.Level.BODY
                } else {
                    HttpLoggingInterceptor.Level.NONE
                }
            }
        )
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS) // Solver limit is 15s (+ diagnostic solve)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val retrofit: Retrofit = Retrofit.Builder()
        .baseUrl(BuildConfig.BASE_URL)
        .client(okHttpClient)
        .addConverterFactory(GsonConverterFactory.create(gson))
        .build()

    val apiService: DietApiService = retrofit.create(DietApiService::class.java)

    val repository: DietRepository = DietRepository(apiService, tokenStore, gson)
}
