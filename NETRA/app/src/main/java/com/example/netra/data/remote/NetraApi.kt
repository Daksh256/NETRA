package com.example.netra.data.remote

import com.example.netra.data.remote.dto.MeshSyncRequest
import com.example.netra.data.remote.dto.MeshSyncResponse
import com.example.netra.data.remote.dto.ReportPayload
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Streaming

/**
 * Retrofit interface targeting the FastAPI backend.
 * Endpoints mirror the server's /api/v1/reports routes.
 */
interface NetraApi {

    /**
     * Idempotent report ingestion. The server deduplicates on [ReportPayload.id].
     */
    @POST("api/v1/reports/ingest")
    suspend fun ingestReport(@Body payload: ReportPayload): Response<Unit>

    /**
     * Fetch all reports stored on the server.
     */
    @GET("api/v1/reports")
    suspend fun getReports(): Response<List<ReportPayload>>

    /**
     * SSE stream for real-time report updates.
     * Returns a raw [ResponseBody]; the caller reads the event stream
     * line-by-line. Full SSE parsing will be added in feature work.
     */
    @Streaming
    @GET("api/v1/reports/stream")
    suspend fun streamReports(): Response<ResponseBody>

    /**
     * Batch-sync peer locations to the mesh backend.
     * Sends the latest known position for every peer this device has seen.
     */
    @POST("api/v1/mesh/sync")
    suspend fun syncMeshPeers(@Body body: MeshSyncRequest): MeshSyncResponse
}
