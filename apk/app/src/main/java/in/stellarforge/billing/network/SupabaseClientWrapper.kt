package `in`.stellarforge.billing.network

import `in`.stellarforge.billing.BuildConfig
import `in`.stellarforge.billing.auth.AuthManager
import `in`.stellarforge.billing.sync.DebugLog
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.user.UserSession
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SupabaseClientWrapper @Inject constructor(
    private val authManager: AuthManager
) {
    val client = createSupabaseClient(
        supabaseUrl = BuildConfig.SUPABASE_URL,
        supabaseKey = BuildConfig.SUPABASE_ANON_KEY
    ) {
        install(Auth)
        install(Postgrest)
    }

    init {
        // Restore saved JWT session so RLS-protected API calls succeed after app restart
        val accessToken = authManager.getAccessToken()
        val refreshToken = authManager.getRefreshToken()
        if (!accessToken.isNullOrBlank() && !refreshToken.isNullOrBlank()) {
            try {
                runBlocking {
                    client.auth.importSession(
                        UserSession(
                            accessToken = accessToken,
                            refreshToken = refreshToken,
                            expiresIn = 3600,
                            tokenType = "bearer",
                            user = null
                        )
                    )
                    DebugLog.log("Auth", "Session restored from encrypted prefs")
                }
            } catch (e: Exception) {
                DebugLog.log("Auth", "Session restore failed: ${e.message}")
            }
        }
    }

    suspend fun signIn(email: String, password: String): Result<Unit> {
        return try {
            client.auth.signInWith(Email) {
                this.email = email
                this.password = password
            }
            val session = client.auth.currentSessionOrNull()
            val userEmail = session?.user?.email ?: email
            val accessToken = session?.accessToken ?: ""
            val refreshToken = session?.refreshToken ?: ""
            authManager.saveSession(userEmail, accessToken, refreshToken)
            DebugLog.log("Auth", "Sign-in successful")
            Result.success(Unit)
        } catch (e: Exception) {
            DebugLog.log("Auth", "Sign-in failed: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun signOut() {
        try {
            client.auth.signOut()
        } catch (e: Exception) {
            DebugLog.log("Auth", "Sign-out error: ${e.message}")
        }
        authManager.signOut()
    }

    suspend fun upsertRow(tableName: String, payloadJson: String): Result<Unit> {
        return try {
            client.postgrest[tableName].upsert(kotlinx.serialization.json.Json.parseToJsonElement(payloadJson))
            Result.success(Unit)
        } catch (e: Exception) {
            DebugLog.log("Sync", "Upsert failed on $tableName: ${e.message}")
            Result.failure(e)
        }
    }

    /**
     * Paged fetch. Tables with updated_at use it for incremental sync; tables that only have
     * created_at (items, bills, bill_items) fall back to created_at ordering.
     * When since <= 0 (initial sync) all rows are fetched without any timestamp filter.
     */
    suspend fun fetchRowsSince(tableName: String, since: Long, pageSize: Long = 100): Result<List<JsonObject>> {
        return try {
            val pkColumn = if (tableName == "store_settings") "key" else "id"
            // Tables in Supabase that do NOT have an updated_at column – use created_at instead
            val usesCreatedAt = tableName in setOf("items", "bills", "bill_items")
            val tsColumn = if (usesCreatedAt) "created_at" else "updated_at"

            val result = if (since <= 0L) {
                // Initial sync: fetch all rows ordered by timestamp ASC then PK ASC (no filter)
                // Using tsColumn for both initial + incremental ensures consistent pagination
                client.postgrest[tableName].select {
                    order(column = tsColumn, order = Order.ASCENDING)
                    order(column = pkColumn, order = Order.ASCENDING)
                    limit(count = pageSize)
                }.decodeList<JsonObject>()
            } else {
                val isoSince = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).apply {
                    timeZone = java.util.TimeZone.getTimeZone("UTC")
                }.format(java.util.Date(since))

                client.postgrest[tableName].select {
                    filter { gte(tsColumn, isoSince) }
                    order(column = tsColumn, order = Order.ASCENDING)
                    order(column = pkColumn, order = Order.ASCENDING)
                    limit(count = pageSize)
                }.decodeList<JsonObject>()
            }
            Result.success(result)
        } catch (e: Exception) {
            DebugLog.log("Sync", "Fetch failed on $tableName: ${e.message}")
            Result.failure(e)
        }
    }

    /**
     * Direct fallback fetch of items for a specific bill id if local room database is missing them
     */
    suspend fun fetchItemsForBill(billId: String): Result<List<JsonObject>> {
        return try {
            val result = client.postgrest["bill_items"].select {
                filter { eq("bill_id", billId) }
            }.decodeList<JsonObject>()
            Result.success(result)
        } catch (e: Exception) {
            DebugLog.log("Sync", "Fetch bill_items for $billId failed: ${e.message}")
            Result.failure(e)
        }
    }
}
