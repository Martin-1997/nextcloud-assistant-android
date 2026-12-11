package com.zeitlerit.ncassistant.di

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import com.zeitlerit.ncassistant.BuildConfig
import com.zeitlerit.ncassistant.data.api.AssistantApi
import com.zeitlerit.ncassistant.data.network.AuthInterceptor
import com.zeitlerit.ncassistant.data.repository.Clock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

/** Placeholder: [AuthInterceptor] rewrites every request to the account's real server. */
const val PLACEHOLDER_BASE_URL = "https://dynamic.invalid/"

// Some endpoints (file uploads, previews) can be slow on small servers.
private const val READ_TIMEOUT_SECONDS = 60L

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides
    @Singleton
    fun provideJson(): Json = AppJson

    @Provides
    @Singleton
    fun provideOkHttpClient(authInterceptor: AuthInterceptor): OkHttpClient {
        val builder =
            OkHttpClient
                .Builder()
                .addInterceptor(authInterceptor)
                .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (BuildConfig.DEBUG) {
            builder.addInterceptor(HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC })
        }
        return builder.build()
    }

    @Provides
    @Singleton
    fun provideRetrofit(
        okHttpClient: OkHttpClient,
        json: Json,
    ): Retrofit = buildRetrofit(PLACEHOLDER_BASE_URL, okHttpClient, json)

    @Provides
    @Singleton
    fun provideAssistantApi(retrofit: Retrofit): AssistantApi = retrofit.create(AssistantApi::class.java)

    @Provides
    fun provideClock(): Clock = Clock { TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis()) }
}

val AppJson =
    Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
        encodeDefaults = true
        coerceInputValues = true
    }

fun buildRetrofit(
    baseUrl: String,
    okHttpClient: OkHttpClient,
    json: Json = AppJson,
): Retrofit =
    Retrofit
        .Builder()
        .baseUrl(baseUrl)
        .client(okHttpClient)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
