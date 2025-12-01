package com.example.newtes

import com.google.gson.annotations.SerializedName
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.*

// --- DATA MODELS ---
// (Kita taruh sini biar ApiService kenal tipe datanya)

data class ScanAbsensiRequest(
    @SerializedName("metode") val metode: String,
    @SerializedName("latitude") val latitude: Double = 0.0,
    @SerializedName("longitude") val longitude: Double = 0.0,
    @SerializedName("android_id") val androidId: String = "",
    @SerializedName("kodeqr") val kodeQr: String? = null,
    @SerializedName("face_embedding") val faceEmbedding: List<Float>? = null
)

data class RegisterFaceRequest(
    @SerializedName("embedding") val embedding: List<Float>
)

data class ScanAbsensiResponse(
    @SerializedName("message") val message: String?,
    @SerializedName("error") val error: String?
)

data class FaceStatusResponse(
    @SerializedName("is_registered") val isRegistered: Boolean,
    @SerializedName("face_count") val faceCount: Int
)

// --- INTERFACE API SERVICE (UPDATE LENGKAP) ---
interface ApiService {

    // 1. Absen QR & Wajah (GABUNGAN)
    @POST("api/scan")
    suspend fun scanAbsensi(
        @Header("Authorization") token: String,
        @Body request: ScanAbsensiRequest
    ): Response<ScanAbsensiResponse>

    // 2. Lembur
    @Multipart
    @POST("api/lembur/start")
    suspend fun startLembur(
        @Header("Authorization") token: String,
        @Part splFile: MultipartBody.Part,
        @Part("latitude") latitude: RequestBody,
        @Part("longitude") longitude: RequestBody,
        @Part("android_id") androidId: RequestBody,
        @Part("kodeqr") kodeqr: RequestBody
    ): Response<LemburResponse>

    // 3. Cuti
    @Multipart
    @POST("api/cuti")
    suspend fun submitCuti(
        @Header("Authorization") token: String,
        @Part("alasan") alasan: RequestBody,
        @Part("tanggal_mulai") tanggalMulai: RequestBody,
        @Part("tanggal_selesai") tanggalSelesai: RequestBody,
        @Part("keterangan") keterangan: RequestBody,
        @Part suket: MultipartBody.Part?
    ): Response<LemburResponse>

    // 4. Face Recognition (BARU)
    @POST("api/face/register")
    suspend fun registerFace(
        @Header("Authorization") token: String,
        @Body request: RegisterFaceRequest
    ): Response<ScanAbsensiResponse>

    @GET("api/face/status")
    suspend fun checkFaceStatus(
        @Header("Authorization") token: String
    ): Response<FaceStatusResponse>
}

// Object Retrofit (Singleton)
object RetrofitClient {
    private const val BASE_URL = "https://sitekadfacebe-production.up.railway.app/v1/"

    val instance: ApiService by lazy {
        val retrofit = Retrofit.Builder()
            .baseUrl(BASE_URL)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
        retrofit.create(ApiService::class.java)
    }
}

// Object Retrofit Khusus Cuti (Opsional, kalau URL-nya beda port/alamat)
// Kalau sama, pakai RetrofitClient di atas saja sudah cukup.
object RetrofitClientCuti {
    private const val BASE_URL = "https://sitekadfacebe-production.up.railway.app/v1/"

    val instance: ApiService by lazy {
        val retrofit = Retrofit.Builder()
            .baseUrl(BASE_URL)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
        retrofit.create(ApiService::class.java)
    }
}