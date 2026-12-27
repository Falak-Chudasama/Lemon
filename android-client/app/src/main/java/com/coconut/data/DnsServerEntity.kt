package com.coconut.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import java.util.UUID

object DnsScheduleMode {
    const val ALWAYS = "ALWAYS"
    const val FREE_TIME = "FREE_TIME"
    const val FOCUS_NIGHT = "FOCUS_NIGHT"
}

object DnsServerRole {
    const val FILTER = "FILTER"
    const val FALLBACK = "FALLBACK"
}

object DnsProtocol {
    const val DOH = "DOH"
    const val DOT = "DOT"
    const val UDP = "UDP"
}

@Entity(tableName = "dns_servers")
data class DnsServerEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val protocol: String = DnsProtocol.DOH,
    val endpoint: String,
    val primaryIp: String = "",
    val secondaryIp: String = "",
    val port: Int = 443,
    val role: String = DnsServerRole.FILTER,
    val scheduleMode: String = DnsScheduleMode.ALWAYS,
    val isEnabled: Boolean = true,
    val isPreset: Boolean = false,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface DnsServerDao {
    @Query("SELECT * FROM dns_servers ORDER BY sortOrder ASC, name ASC")
    fun observeAll(): Flow<List<DnsServerEntity>>

    @Query("SELECT * FROM dns_servers ORDER BY sortOrder ASC, name ASC")
    suspend fun getAllOnce(): List<DnsServerEntity>

    @Query("SELECT * FROM dns_servers WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DnsServerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(server: DnsServerEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(servers: List<DnsServerEntity>)

    @Update
    suspend fun update(server: DnsServerEntity)

    @Query("DELETE FROM dns_servers WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM dns_servers")
    suspend fun clearAll()

    @Query("SELECT COUNT(*) FROM dns_servers")
    suspend fun count(): Int
}

object DnsServerDefaults {
    fun seedServers(now: Long = System.currentTimeMillis()): List<DnsServerEntity> = listOf(
        DnsServerEntity(
            id = "preset_quad9_sec",
            name = "Quad9 Security",
            protocol = DnsProtocol.DOH,
            endpoint = "https://dns.quad9.net/dns-query",
            primaryIp = "9.9.9.9",
            secondaryIp = "149.112.112.112",
            port = 443,
            role = DnsServerRole.FILTER,
            scheduleMode = DnsScheduleMode.ALWAYS,
            isEnabled = true,
            isPreset = true,
            sortOrder = 0,
            createdAt = now,
            updatedAt = now
        ),
        DnsServerEntity(
            id = "preset_cloudflare_sec",
            name = "Cloudflare Security",
            protocol = DnsProtocol.DOH,
            endpoint = "https://security.cloudflare-dns.com/dns-query",
            primaryIp = "1.1.1.2",
            secondaryIp = "1.0.0.2",
            port = 443,
            role = DnsServerRole.FILTER,
            scheduleMode = DnsScheduleMode.FREE_TIME,
            isEnabled = true,
            isPreset = true,
            sortOrder = 1,
            createdAt = now,
            updatedAt = now
        ),
        DnsServerEntity(
            id = "preset_adguard_default",
            name = "AdGuard Default",
            protocol = DnsProtocol.DOH,
            endpoint = "https://dns.adguard-dns.com/dns-query",
            primaryIp = "94.140.14.14",
            secondaryIp = "94.140.15.15",
            port = 443,
            role = DnsServerRole.FILTER,
            scheduleMode = DnsScheduleMode.FREE_TIME,
            isEnabled = false,
            isPreset = true,
            sortOrder = 2,
            createdAt = now,
            updatedAt = now
        ),
        DnsServerEntity(
            id = "preset_adguard_family",
            name = "AdGuard Family",
            protocol = DnsProtocol.DOH,
            endpoint = "https://family.adguard-dns.com/dns-query",
            primaryIp = "94.140.14.15",
            secondaryIp = "94.140.15.16",
            port = 443,
            role = DnsServerRole.FILTER,
            scheduleMode = DnsScheduleMode.FOCUS_NIGHT,
            isEnabled = true,
            isPreset = true,
            sortOrder = 3,
            createdAt = now,
            updatedAt = now
        ),
        DnsServerEntity(
            id = "preset_cleanbrowsing_family",
            name = "CleanBrowsing Family",
            protocol = DnsProtocol.DOH,
            endpoint = "https://doh.cleanbrowsing.org/doh/family-filter/",
            primaryIp = "185.228.168.168",
            secondaryIp = "185.228.169.168",
            port = 443,
            role = DnsServerRole.FILTER,
            scheduleMode = DnsScheduleMode.FOCUS_NIGHT,
            isEnabled = true,
            isPreset = true,
            sortOrder = 4,
            createdAt = now,
            updatedAt = now
        )
    )
}
