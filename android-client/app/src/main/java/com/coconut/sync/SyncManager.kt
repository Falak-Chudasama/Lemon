package com.coconut.sync

import android.content.Context
import com.coconut.data.AppDatabase
import com.coconut.data.BlocklistSourceEntity
import com.coconut.data.DnsConfigurationEntity
import com.coconut.data.DnsScheduleEntity
import com.coconut.data.DnsServerEntity
import com.coconut.data.DomainChangeRequestEntity
import com.coconut.data.DomainRuleEntity
import com.coconut.data.FocusStateEntity
import com.coconut.data.OutboxOpEntity
import com.coconut.data.QuarantineEntity
import com.coconut.data.SnappedAppEntity
import com.coconut.data.StrictModeConfigEntity
import com.coconut.policy.LemonPolicyCoordinator
import com.coconut.sync.SyncJson.boolVal
import com.coconut.sync.SyncJson.intVal
import com.coconut.sync.SyncJson.longVal
import com.coconut.sync.SyncJson.str
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.util.UUID

class SyncManager private constructor(context: Context) {
    private val appContext = context.applicationContext
    val db: AppDatabase = AppDatabase.get(appContext)
    val prefs: SyncPreferences = SyncPreferences(appContext)
    val client: SyncClient = SyncClient()

    private val syncMutex = Mutex()
    private val quickSyncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun observePendingCount(): Flow<Int> = db.outboxDao().observePendingCount()

    suspend fun enqueueOp(
        entity: String,
        recordId: String,
        action: String,
        fields: JsonObject,
        editedAtIso: String = SyncJson.nowUtcIso()
    ) {
        db.outboxDao().insert(
            OutboxOpEntity(
                opId = UUID.randomUUID().toString(),
                entity = entity,
                recordId = recordId,
                action = action,
                fieldsJson = SyncJson.json.encodeToString(fields),
                editedAtIso = editedAtIso,
                status = "pending"
            )
        )
        SyncWorker.enqueueImmediate(appContext)
        quickSyncScope.launch {
            syncNow()
        }
    }

    // --- Typed Outbox Helpers ---

    suspend fun enqueueSnappedApp(app: SnappedAppEntity) = enqueueOp(
        entity = "snapped_app",
        recordId = app.packageName,
        action = "create",
        fields = buildJsonObject {
            put("package_name", JsonPrimitive(app.packageName))
            put("application_name", JsonPrimitive(app.applicationName))
            put("category", JsonPrimitive(app.category))
            put("first_snapped_at", JsonPrimitive(app.firstSnappedAt))
            put("last_applied_at", JsonPrimitive(app.lastAppliedAt))
            put("desired_state", JsonPrimitive(app.desiredState))
            put("actual_state", JsonPrimitive(app.actualState))
            put("uninstall_blocked", JsonPrimitive(app.uninstallBlocked))
            put("installation_state", JsonPrimitive(app.installationState))
            put("last_verified_at", JsonPrimitive(app.lastVerifiedAt))
            app.lastError?.let { put("last_error", JsonPrimitive(it)) }
            put("created_at", JsonPrimitive(app.createdAt))
            put("updated_at", JsonPrimitive(app.updatedAt))
        }
    )

    suspend fun enqueueSnappedAppDelete(packageName: String) = enqueueOp(
        entity = "snapped_app",
        recordId = packageName,
        action = "delete",
        fields = JsonObject(emptyMap())
    )

    suspend fun enqueueDomainRule(rule: DomainRuleEntity) = enqueueOp(
        entity = "domain_rule",
        recordId = rule.domain,
        action = "create",
        fields = buildJsonObject {
            put("domain", JsonPrimitive(rule.domain))
            put("rule_type", JsonPrimitive(rule.ruleType))
            put("is_enabled", JsonPrimitive(rule.isEnabled))
            put("source", JsonPrimitive(rule.source))
            put("created_at", JsonPrimitive(rule.createdAt))
            put("updated_at", JsonPrimitive(rule.updatedAt))
        }
    )

    suspend fun enqueueDomainRuleDelete(domain: String) = enqueueOp(
        entity = "domain_rule",
        recordId = domain,
        action = "delete",
        fields = JsonObject(emptyMap())
    )

    suspend fun enqueueDnsServer(server: DnsServerEntity) = enqueueOp(
        entity = "dns_server",
        recordId = server.id,
        action = "create",
        fields = buildJsonObject {
            put("id", JsonPrimitive(server.id))
            put("name", JsonPrimitive(server.name))
            put("protocol", JsonPrimitive(server.protocol))
            put("endpoint", JsonPrimitive(server.endpoint))
            put("primary_ip", JsonPrimitive(server.primaryIp))
            put("secondary_ip", JsonPrimitive(server.secondaryIp))
            put("port", JsonPrimitive(server.port))
            put("role", JsonPrimitive(server.role))
            put("schedule_mode", JsonPrimitive(server.scheduleMode))
            put("is_enabled", JsonPrimitive(server.isEnabled))
            put("is_preset", JsonPrimitive(server.isPreset))
            put("sort_order", JsonPrimitive(server.sortOrder))
            put("created_at", JsonPrimitive(server.createdAt))
            put("updated_at", JsonPrimitive(server.updatedAt))
        }
    )

    suspend fun enqueueDnsServerDelete(id: String) = enqueueOp(
        entity = "dns_server",
        recordId = id,
        action = "delete",
        fields = JsonObject(emptyMap())
    )

    suspend fun enqueueDnsSchedule(s: DnsScheduleEntity) = enqueueOp(
        entity = "dns_schedule",
        recordId = "1",
        action = "update",
        fields = buildJsonObject {
            put("enabled", JsonPrimitive(s.enabled))
            put("start_hour", JsonPrimitive(s.startHour))
            put("start_minute", JsonPrimitive(s.startMinute))
            put("end_hour", JsonPrimitive(s.endHour))
            put("end_minute", JsonPrimitive(s.endMinute))
            put("last_evaluated_at_epoch_millis", JsonPrimitive(s.lastEvaluatedAtEpochMillis))
        }
    )

    suspend fun enqueueDnsConfig(c: DnsConfigurationEntity) = enqueueOp(
        entity = "dns_config",
        recordId = "1",
        action = "update",
        fields = buildJsonObject {
            put("manual_dns_enabled", JsonPrimitive(c.manualDnsEnabled))
            put("manual_dns_confirmed", JsonPrimitive(c.manualDnsConfirmed))
            put("block_threats", JsonPrimitive(c.blockThreats))
            put("block_adult_content", JsonPrimitive(c.blockAdultContent))
            put("block_ads_trackers", JsonPrimitive(c.blockAdsTrackers))
            put("auto_update", JsonPrimitive(c.autoUpdate))
            put("wifi_only", JsonPrimitive(c.wifiOnly))
            put("dns_cache_enabled", JsonPrimitive(c.dnsCacheEnabled))
            put("last_update_timestamp", JsonPrimitive(c.lastUpdateTimestamp))
            put("primary_upstream", JsonPrimitive(c.primaryUpstream))
            put("secondary_upstream", JsonPrimitive(c.secondaryUpstream))
            put("custom_upstream_endpoint", JsonPrimitive(c.customUpstreamEndpoint))
            put("upstream_protocol", JsonPrimitive(c.upstreamProtocol))
            put("safe_search_enabled", JsonPrimitive(c.safeSearchEnabled))
            put("youtube_restricted_enabled", JsonPrimitive(c.youtubeRestrictedEnabled))
            put("block_youtube_shorts", JsonPrimitive(c.blockYoutubeShorts))
        }
    )

    suspend fun enqueueFocusState(f: FocusStateEntity) = enqueueOp(
        entity = "focus_state",
        recordId = "1",
        action = "update",
        fields = buildJsonObject {
            put("is_active", JsonPrimitive(f.isActive))
            put("started_at_ms", JsonPrimitive(f.startedAtMs))
            put("ends_at_ms", JsonPrimitive(f.endsAtMs))
            put("duration_minutes", JsonPrimitive(f.durationMinutes))
            put("label", JsonPrimitive(f.label))
        }
    )

    suspend fun enqueueQuarantineState(q: QuarantineEntity) = enqueueOp(
        entity = "quarantine_state",
        recordId = "1",
        action = "update",
        fields = buildJsonObject {
            put("is_active", JsonPrimitive(q.isActive))
            put("start_time_epoch_millis", JsonPrimitive(q.startTimeEpochMillis))
            put("duration_minutes", JsonPrimitive(q.durationMinutes))
            put("end_time_epoch_millis", JsonPrimitive(q.endTimeEpochMillis))
            put("selected_packages", JsonPrimitive(q.selectedPackages))
            put("last_evaluated_epoch_millis", JsonPrimitive(q.lastEvaluatedEpochMillis))
        }
    )

    suspend fun enqueueDomainChangeRequest(r: DomainChangeRequestEntity) = enqueueOp(
        entity = "domain_change_request",
        recordId = r.requestId,
        action = "create",
        fields = buildJsonObject {
            put("request_id", JsonPrimitive(r.requestId))
            put("normalized_domain", JsonPrimitive(r.normalizedDomain))
            put("operation", JsonPrimitive(r.operation))
            put("created_at_epoch_millis", JsonPrimitive(r.createdAtEpochMillis))
            put("effective_at_epoch_millis", JsonPrimitive(r.effectiveAtEpochMillis))
            put("status", JsonPrimitive(r.status))
            put("created_timezone_id", JsonPrimitive(r.createdTimeZoneId))
            put("last_evaluated_at_epoch_millis", JsonPrimitive(r.lastEvaluatedAtEpochMillis))
        }
    )

    suspend fun enqueueStrictMode(s: StrictModeConfigEntity) = enqueueOp(
        entity = "strict_mode_config",
        recordId = "1",
        action = "update",
        fields = buildJsonObject {
            put("is_enabled", JsonPrimitive(s.isEnabled))
            s.passcodeHash?.let { put("passcode_hash", JsonPrimitive(it)) }
            s.passcodeSalt?.let { put("passcode_salt", JsonPrimitive(it)) }
            put("unlock_delay_minutes", JsonPrimitive(s.unlockDelayMinutes))
            put("unlock_request_timestamp", JsonPrimitive(s.unlockRequestTimestamp))
            put("temporary_unlock_until", JsonPrimitive(s.temporaryUnlockUntil))
        }
    )

    suspend fun enqueueSetting(key: String, value: String) = enqueueOp(
        entity = "android_settings",
        recordId = key,
        action = "update",
        fields = buildJsonObject {
            put("key", JsonPrimitive(key))
            put("value", JsonPrimitive(value))
            put("updated_at", JsonPrimitive(System.currentTimeMillis()))
        }
    )

    /**
     * Pushes a complete snapshot of local state into the outbox once (used on upgrade
     * when local DB already has snapped apps/sites before sync existed).
     */
    suspend fun pushFullBackupNow(): Boolean {
        val nowIso = SyncJson.nowUtcIso()
        val ops = mutableListOf<OutboxOpEntity>()
        fun add(entity: String, id: String, action: String, fields: JsonObject) {
            ops.add(
                OutboxOpEntity(
                    opId = UUID.randomUUID().toString(),
                    entity = entity,
                    recordId = id,
                    action = action,
                    fieldsJson = SyncJson.json.encodeToString(fields),
                    editedAtIso = nowIso,
                    status = "pending"
                )
            )
        }
        db.snappedAppDao().getAllOnce().forEach { app ->
            add("snapped_app", app.packageName, "create", buildJsonObject {
                put("package_name", JsonPrimitive(app.packageName))
                put("application_name", JsonPrimitive(app.applicationName))
                put("category", JsonPrimitive(app.category))
                put("first_snapped_at", JsonPrimitive(app.firstSnappedAt))
                put("last_applied_at", JsonPrimitive(app.lastAppliedAt))
                put("desired_state", JsonPrimitive(app.desiredState))
                put("actual_state", JsonPrimitive(app.actualState))
                put("uninstall_blocked", JsonPrimitive(app.uninstallBlocked))
                put("installation_state", JsonPrimitive(app.installationState))
                put("last_verified_at", JsonPrimitive(app.lastVerifiedAt))
                put("created_at", JsonPrimitive(app.createdAt))
                put("updated_at", JsonPrimitive(app.updatedAt))
            })
        }
        db.domainRuleDao().getAllOnce().forEach { rule ->
            add("domain_rule", rule.domain, "create", buildJsonObject {
                put("domain", JsonPrimitive(rule.domain))
                put("rule_type", JsonPrimitive(rule.ruleType))
                put("is_enabled", JsonPrimitive(rule.isEnabled))
                put("source", JsonPrimitive(rule.source))
                put("created_at", JsonPrimitive(rule.createdAt))
                put("updated_at", JsonPrimitive(rule.updatedAt))
            })
        }
        db.dnsServerDao().getAllOnce().forEach { s ->
            add("dns_server", s.id, "create", buildJsonObject {
                put("id", JsonPrimitive(s.id))
                put("name", JsonPrimitive(s.name))
                put("protocol", JsonPrimitive(s.protocol))
                put("endpoint", JsonPrimitive(s.endpoint))
                put("primary_ip", JsonPrimitive(s.primaryIp))
                put("secondary_ip", JsonPrimitive(s.secondaryIp))
                put("port", JsonPrimitive(s.port))
                put("role", JsonPrimitive(s.role))
                put("schedule_mode", JsonPrimitive(s.scheduleMode))
                put("is_enabled", JsonPrimitive(s.isEnabled))
                put("is_preset", JsonPrimitive(s.isPreset))
                put("sort_order", JsonPrimitive(s.sortOrder))
                put("created_at", JsonPrimitive(s.createdAt))
                put("updated_at", JsonPrimitive(s.updatedAt))
            })
        }
        db.dnsScheduleDao().getSchedule()?.let { s ->
            add("dns_schedule", "1", "update", buildJsonObject {
                put("enabled", JsonPrimitive(s.enabled))
                put("start_hour", JsonPrimitive(s.startHour))
                put("start_minute", JsonPrimitive(s.startMinute))
                put("end_hour", JsonPrimitive(s.endHour))
                put("end_minute", JsonPrimitive(s.endMinute))
                put("last_evaluated_at_epoch_millis", JsonPrimitive(s.lastEvaluatedAtEpochMillis))
            })
        }
        db.dnsConfigurationDao().getConfiguration()?.let { c ->
            add("dns_config", "1", "update", buildJsonObject {
                put("manual_dns_enabled", JsonPrimitive(c.manualDnsEnabled))
                put("manual_dns_confirmed", JsonPrimitive(c.manualDnsConfirmed))
                put("block_threats", JsonPrimitive(c.blockThreats))
                put("block_adult_content", JsonPrimitive(c.blockAdultContent))
                put("block_ads_trackers", JsonPrimitive(c.blockAdsTrackers))
                put("auto_update", JsonPrimitive(c.autoUpdate))
                put("wifi_only", JsonPrimitive(c.wifiOnly))
                put("dns_cache_enabled", JsonPrimitive(c.dnsCacheEnabled))
                put("last_update_timestamp", JsonPrimitive(c.lastUpdateTimestamp))
                put("primary_upstream", JsonPrimitive(c.primaryUpstream))
                put("secondary_upstream", JsonPrimitive(c.secondaryUpstream))
                put("custom_upstream_endpoint", JsonPrimitive(c.customUpstreamEndpoint))
                put("upstream_protocol", JsonPrimitive(c.upstreamProtocol))
                put("safe_search_enabled", JsonPrimitive(c.safeSearchEnabled))
                put("youtube_restricted_enabled", JsonPrimitive(c.youtubeRestrictedEnabled))
                put("block_youtube_shorts", JsonPrimitive(c.blockYoutubeShorts))
            })
        }
        db.focusStateDao().get()?.let { f ->
            add("focus_state", "1", "update", buildJsonObject {
                put("is_active", JsonPrimitive(f.isActive))
                put("started_at_ms", JsonPrimitive(f.startedAtMs))
                put("ends_at_ms", JsonPrimitive(f.endsAtMs))
                put("duration_minutes", JsonPrimitive(f.durationMinutes))
                put("label", JsonPrimitive(f.label))
            })
        }
        db.domainChangeRequestDao().getAllOnce().forEach { r ->
            add("domain_change_request", r.requestId, "create", buildJsonObject {
                put("request_id", JsonPrimitive(r.requestId))
                put("normalized_domain", JsonPrimitive(r.normalizedDomain))
                put("operation", JsonPrimitive(r.operation))
                put("created_at_epoch_millis", JsonPrimitive(r.createdAtEpochMillis))
                put("effective_at_epoch_millis", JsonPrimitive(r.effectiveAtEpochMillis))
                put("status", JsonPrimitive(r.status))
                put("created_timezone_id", JsonPrimitive(r.createdTimeZoneId))
                put("last_evaluated_at_epoch_millis", JsonPrimitive(r.lastEvaluatedAtEpochMillis))
            })
        }
        if (ops.isNotEmpty()) {
            db.outboxDao().insertAll(ops)
        }
        prefs.hasSeededInitialBackup = true
        return syncNow()
    }

    suspend fun syncNow(): Boolean = syncMutex.withLock {
        val baseUrl = prefs.serverUrl.value
        // Cherry-parity instant fast-fail (<2ms) when Tailscale VPN is not connected — no 8s timeout stalls!
        if (SyncWorker.isTailscaleUrl(baseUrl) && !SyncWorker.isTailscaleConnected(appContext)) {
            prefs.setSyncState(connected = false, status = "Tailscale disconnected")
            return false
        }
        prefs.setSyncing(true)
        try {
            // If upgrading an existing device with local data & never backed up yet, seed outbox first
            if (!prefs.hasSeededInitialBackup) {
                val hasLocalUserState = db.snappedAppDao().count() > 0 ||
                    db.domainRuleDao().getAllOnce().isNotEmpty()
                if (hasLocalUserState) {
                    val nowIso = SyncJson.nowUtcIso()
                    val seedOps = mutableListOf<OutboxOpEntity>()
                    db.snappedAppDao().getAllOnce().forEach { app ->
                        seedOps.add(
                            OutboxOpEntity(
                                opId = "seed-snap-${app.packageName}",
                                entity = "snapped_app",
                                recordId = app.packageName,
                                action = "create",
                                fieldsJson = SyncJson.json.encodeToString(buildJsonObject {
                                    put("package_name", JsonPrimitive(app.packageName))
                                    put("application_name", JsonPrimitive(app.applicationName))
                                    put("category", JsonPrimitive(app.category))
                                    put("first_snapped_at", JsonPrimitive(app.firstSnappedAt))
                                    put("last_applied_at", JsonPrimitive(app.lastAppliedAt))
                                    put("desired_state", JsonPrimitive(app.desiredState))
                                    put("actual_state", JsonPrimitive(app.actualState))
                                    put("uninstall_blocked", JsonPrimitive(app.uninstallBlocked))
                                    put("installation_state", JsonPrimitive(app.installationState))
                                    put("last_verified_at", JsonPrimitive(app.lastVerifiedAt))
                                    put("created_at", JsonPrimitive(app.createdAt))
                                    put("updated_at", JsonPrimitive(app.updatedAt))
                                }),
                                editedAtIso = nowIso,
                                status = "pending"
                            )
                        )
                    }
                    db.domainRuleDao().getAllOnce().forEach { rule ->
                        seedOps.add(
                            OutboxOpEntity(
                                opId = "seed-rule-${rule.domain}",
                                entity = "domain_rule",
                                recordId = rule.domain,
                                action = "create",
                                fieldsJson = SyncJson.json.encodeToString(buildJsonObject {
                                    put("domain", JsonPrimitive(rule.domain))
                                    put("rule_type", JsonPrimitive(rule.ruleType))
                                    put("is_enabled", JsonPrimitive(rule.isEnabled))
                                    put("source", JsonPrimitive(rule.source))
                                    put("created_at", JsonPrimitive(rule.createdAt))
                                    put("updated_at", JsonPrimitive(rule.updatedAt))
                                }),
                                editedAtIso = nowIso,
                                status = "pending"
                            )
                        )
                    }
                    db.dnsServerDao().getAllOnce().forEach { s ->
                        seedOps.add(
                            OutboxOpEntity(
                                opId = "seed-dns-${s.id}",
                                entity = "dns_server",
                                recordId = s.id,
                                action = "create",
                                fieldsJson = SyncJson.json.encodeToString(buildJsonObject {
                                    put("id", JsonPrimitive(s.id))
                                    put("name", JsonPrimitive(s.name))
                                    put("protocol", JsonPrimitive(s.protocol))
                                    put("endpoint", JsonPrimitive(s.endpoint))
                                    put("primary_ip", JsonPrimitive(s.primaryIp))
                                    put("secondary_ip", JsonPrimitive(s.secondaryIp))
                                    put("port", JsonPrimitive(s.port))
                                    put("role", JsonPrimitive(s.role))
                                    put("schedule_mode", JsonPrimitive(s.scheduleMode))
                                    put("is_enabled", JsonPrimitive(s.isEnabled))
                                    put("is_preset", JsonPrimitive(s.isPreset))
                                    put("sort_order", JsonPrimitive(s.sortOrder))
                                    put("created_at", JsonPrimitive(s.createdAt))
                                    put("updated_at", JsonPrimitive(s.updatedAt))
                                }),
                                editedAtIso = nowIso,
                                status = "pending"
                            )
                        )
                    }
                    db.dnsScheduleDao().getSchedule()?.let { s ->
                        seedOps.add(
                            OutboxOpEntity(
                                opId = "seed-schedule-1",
                                entity = "dns_schedule",
                                recordId = "1",
                                action = "update",
                                fieldsJson = SyncJson.json.encodeToString(buildJsonObject {
                                    put("enabled", JsonPrimitive(s.enabled))
                                    put("start_hour", JsonPrimitive(s.startHour))
                                    put("start_minute", JsonPrimitive(s.startMinute))
                                    put("end_hour", JsonPrimitive(s.endHour))
                                    put("end_minute", JsonPrimitive(s.endMinute))
                                    put("last_evaluated_at_epoch_millis", JsonPrimitive(s.lastEvaluatedAtEpochMillis))
                                }),
                                editedAtIso = nowIso,
                                status = "pending"
                            )
                        )
                    }
                    db.dnsConfigurationDao().getConfiguration()?.let { c ->
                        seedOps.add(
                            OutboxOpEntity(
                                opId = "seed-config-1",
                                entity = "dns_config",
                                recordId = "1",
                                action = "update",
                                fieldsJson = SyncJson.json.encodeToString(buildJsonObject {
                                    put("manual_dns_enabled", JsonPrimitive(c.manualDnsEnabled))
                                    put("manual_dns_confirmed", JsonPrimitive(c.manualDnsConfirmed))
                                    put("block_threats", JsonPrimitive(c.blockThreats))
                                    put("block_adult_content", JsonPrimitive(c.blockAdultContent))
                                    put("block_ads_trackers", JsonPrimitive(c.blockAdsTrackers))
                                    put("auto_update", JsonPrimitive(c.autoUpdate))
                                    put("wifi_only", JsonPrimitive(c.wifiOnly))
                                    put("dns_cache_enabled", JsonPrimitive(c.dnsCacheEnabled))
                                    put("last_update_timestamp", JsonPrimitive(c.lastUpdateTimestamp))
                                    put("primary_upstream", JsonPrimitive(c.primaryUpstream))
                                    put("secondary_upstream", JsonPrimitive(c.secondaryUpstream))
                                    put("custom_upstream_endpoint", JsonPrimitive(c.customUpstreamEndpoint))
                                    put("upstream_protocol", JsonPrimitive(c.upstreamProtocol))
                                    put("safe_search_enabled", JsonPrimitive(c.safeSearchEnabled))
                                    put("youtube_restricted_enabled", JsonPrimitive(c.youtubeRestrictedEnabled))
                                    put("block_youtube_shorts", JsonPrimitive(c.blockYoutubeShorts))
                                }),
                                editedAtIso = nowIso,
                                status = "pending"
                            )
                        )
                    }
                    db.focusStateDao().get()?.let { f ->
                        seedOps.add(
                            OutboxOpEntity(
                                opId = "seed-focus-1",
                                entity = "focus_state",
                                recordId = "1",
                                action = "update",
                                fieldsJson = SyncJson.json.encodeToString(buildJsonObject {
                                    put("is_active", JsonPrimitive(f.isActive))
                                    put("started_at_ms", JsonPrimitive(f.startedAtMs))
                                    put("ends_at_ms", JsonPrimitive(f.endsAtMs))
                                    put("duration_minutes", JsonPrimitive(f.durationMinutes))
                                    put("label", JsonPrimitive(f.label))
                                }),
                                editedAtIso = nowIso,
                                status = "pending"
                            )
                        )
                    }
                    db.domainChangeRequestDao().getAllOnce().forEach { r ->
                        seedOps.add(
                            OutboxOpEntity(
                                opId = "seed-req-${r.requestId}",
                                entity = "domain_change_request",
                                recordId = r.requestId,
                                action = "create",
                                fieldsJson = SyncJson.json.encodeToString(buildJsonObject {
                                    put("request_id", JsonPrimitive(r.requestId))
                                    put("normalized_domain", JsonPrimitive(r.normalizedDomain))
                                    put("operation", JsonPrimitive(r.operation))
                                    put("created_at_epoch_millis", JsonPrimitive(r.createdAtEpochMillis))
                                    put("effective_at_epoch_millis", JsonPrimitive(r.effectiveAtEpochMillis))
                                    put("status", JsonPrimitive(r.status))
                                    put("created_timezone_id", JsonPrimitive(r.createdTimeZoneId))
                                    put("last_evaluated_at_epoch_millis", JsonPrimitive(r.lastEvaluatedAtEpochMillis))
                                }),
                                editedAtIso = nowIso,
                                status = "pending"
                            )
                        )
                    }
                    if (seedOps.isNotEmpty()) db.outboxDao().insertAll(seedOps)
                }
                prefs.hasSeededInitialBackup = true
            }

            val pending = db.outboxDao().getPending()
            var out = client.pushAndPull(baseUrl, prefs.clientId, pending, includeSnapshot = true)
            if (out is SyncOutcome.Offline &&
                (!SyncWorker.isTailscaleUrl(baseUrl) || SyncWorker.isTailscaleConnected(appContext))
            ) {
                // Single quick retry for fresh WireGuard handshake
                delay(300L)
                out = client.pushAndPull(baseUrl, prefs.clientId, pending, includeSnapshot = true)
            }

            return when (out) {
                is SyncOutcome.Offline -> {
                    prefs.setSyncState(connected = false, status = out.reason)
                    false
                }
                is SyncOutcome.Success -> {
                    val resp = out.response
                    val acked = mutableListOf<String>()
                    resp.results.forEach { r ->
                        when (r.status) {
                            "applied", "duplicate" -> acked.add(r.opId)
                            "rejected" -> db.outboxDao().markRejected(r.opId, r.reason)
                        }
                    }
                    if (acked.isNotEmpty()) {
                        db.outboxDao().deleteByIds(acked)
                    }
                    resp.snapshot?.let { applySnapshot(it) }
                    val syncedIso = SyncJson.nowUtcIso()
                    val label = if (acked.isNotEmpty()) "Synced ${acked.size} op(s)" else "Up to date"
                    prefs.setSyncState(connected = true, status = label, syncedAtIso = syncedIso)
                    // Only update active mode / schedule without re-notifying VPN revoked while Tailscale holds the VPN slot
                    if (LemonPolicyCoordinator.getInstance(appContext).vpnRuntimeState.value !=
                        com.coconut.policy.VpnRuntimeState.REVOKED
                    ) {
                        LemonPolicyCoordinator.getInstance(appContext).reconcile("sync_snapshot")
                    }
                    true
                }
            }
        } finally {
            prefs.setSyncing(false)
        }
    }

    private suspend fun applySnapshot(snapshot: JsonObject) {
        val pendingOps = db.outboxDao().getPending()

        // 1. Snapped Apps (restore all snapped apps on fresh install; preserve pending local creates)
        (snapshot["snapped_apps"] as? JsonArray)?.let { arr ->
            val remote = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val pkg = obj.str("package_name") ?: return@mapNotNull null
                SnappedAppEntity(
                    packageName = pkg,
                    applicationName = obj.str("application_name") ?: pkg,
                    category = obj.str("category") ?: "Other",
                    firstSnappedAt = obj.longVal("first_snapped_at") ?: System.currentTimeMillis(),
                    lastAppliedAt = obj.longVal("last_applied_at") ?: System.currentTimeMillis(),
                    desiredState = obj.str("desired_state") ?: "SNAPPED",
                    actualState = obj.str("actual_state") ?: "SNAPPED",
                    uninstallBlocked = obj.boolVal("uninstall_blocked") ?: false,
                    installationState = obj.str("installation_state") ?: "INSTALLED",
                    lastVerifiedAt = obj.longVal("last_verified_at") ?: 0L,
                    lastError = obj.str("last_error"),
                    createdAt = obj.longVal("created_at") ?: System.currentTimeMillis(),
                    updatedAt = obj.longVal("updated_at") ?: System.currentTimeMillis()
                )
            }
            val pendingCreates = pendingOps
                .filter { it.entity == "snapped_app" && it.action == "create" }
                .mapNotNull { db.snappedAppDao().getByPackageName(it.recordId) }
                .filter { local -> remote.none { it.packageName == local.packageName } }
            val pendingDeletes = pendingOps
                .filter { it.entity == "snapped_app" && it.action == "delete" }
                .map { it.recordId }.toSet()
            val merged = (remote.filter { it.packageName !in pendingDeletes } + pendingCreates)
            // Only overwrite if server has records or user explicitly deleted everything
            if (merged.isNotEmpty() || pendingDeletes.isNotEmpty() || db.snappedAppDao().count() == 0) {
                db.snappedAppDao().clearAll()
                if (merged.isNotEmpty()) db.snappedAppDao().insertAll(merged)
            }
        }

        // 2. Domain Rules (Snapped Sites + Allowlist)
        (snapshot["domain_rules"] as? JsonArray)?.let { arr ->
            val remote = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val domain = obj.str("domain") ?: return@mapNotNull null
                DomainRuleEntity(
                    domain = domain,
                    ruleType = obj.str("rule_type") ?: "BLOCK",
                    isEnabled = obj.boolVal("is_enabled") ?: true,
                    source = obj.str("source") ?: "USER",
                    createdAt = obj.longVal("created_at") ?: System.currentTimeMillis(),
                    updatedAt = obj.longVal("updated_at") ?: System.currentTimeMillis()
                )
            }
            val pendingCreates = pendingOps
                .filter { it.entity == "domain_rule" && it.action == "create" }
                .mapNotNull { db.domainRuleDao().getRuleByDomain(it.recordId) }
                .filter { local -> remote.none { it.domain == local.domain } }
            val pendingDeletes = pendingOps
                .filter { it.entity == "domain_rule" && it.action == "delete" }
                .map { it.recordId }.toSet()
            val merged = (remote.filter { it.domain !in pendingDeletes } + pendingCreates)
            if (merged.isNotEmpty() || pendingDeletes.isNotEmpty() || db.domainRuleDao().getAllOnce().isEmpty()) {
                db.domainRuleDao().clearAll()
                if (merged.isNotEmpty()) db.domainRuleDao().insertAll(merged)
            }
        }

        // 3. DNS Servers (multiple parallel upstreams + schedule modes)
        (snapshot["dns_servers"] as? JsonArray)?.let { arr ->
            val remote = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj.str("id") ?: return@mapNotNull null
                val endpoint = obj.str("endpoint") ?: return@mapNotNull null
                DnsServerEntity(
                    id = id,
                    name = obj.str("name") ?: endpoint,
                    protocol = obj.str("protocol") ?: "DOH",
                    endpoint = endpoint,
                    primaryIp = obj.str("primary_ip").orEmpty(),
                    secondaryIp = obj.str("secondary_ip").orEmpty(),
                    port = obj.intVal("port") ?: 443,
                    role = obj.str("role") ?: "FILTER",
                    scheduleMode = obj.str("schedule_mode") ?: "ALWAYS",
                    isEnabled = obj.boolVal("is_enabled") ?: true,
                    isPreset = obj.boolVal("is_preset") ?: false,
                    sortOrder = obj.intVal("sort_order") ?: 0,
                    createdAt = obj.longVal("created_at") ?: System.currentTimeMillis(),
                    updatedAt = obj.longVal("updated_at") ?: System.currentTimeMillis()
                )
            }
            if (remote.isNotEmpty()) {
                val pendingCreates = pendingOps
                    .filter { it.entity == "dns_server" && it.action == "create" }
                    .mapNotNull { db.dnsServerDao().getById(it.recordId) }
                    .filter { local -> remote.none { it.id == local.id } }
                val pendingDeletes = pendingOps
                    .filter { it.entity == "dns_server" && it.action == "delete" }
                    .map { it.recordId }.toSet()
                db.dnsServerDao().clearAll()
                db.dnsServerDao().upsertAll(remote.filter { it.id !in pendingDeletes } + pendingCreates)
            }
        }

        // 4. DNS Schedule — FOREVER FIXED to 11:00 PM – 6:00 AM (23:00–06:00), mandatory
        (snapshot["dns_schedule"] as? JsonObject)?.let { s ->
            db.dnsScheduleDao().insertOrUpdate(
                DnsScheduleEntity(
                    id = 1,
                    enabled = true,
                    startHour = 23,
                    startMinute = 0,
                    endHour = 6,
                    endMinute = 0,
                    lastEvaluatedAtEpochMillis = s.longVal("last_evaluated_at_epoch_millis") ?: 0L
                )
            )
        }

        // 5. DNS Config
        (snapshot["dns_config"] as? JsonObject)?.let { c ->
            val current = db.dnsConfigurationDao().getConfiguration() ?: DnsConfigurationEntity()
            db.dnsConfigurationDao().insertOrUpdate(
                current.copy(
                    id = 1,
                    manualDnsEnabled = c.boolVal("manual_dns_enabled") ?: current.manualDnsEnabled,
                    manualDnsConfirmed = c.boolVal("manual_dns_confirmed") ?: current.manualDnsConfirmed,
                    blockThreats = c.boolVal("block_threats") ?: current.blockThreats,
                    blockAdultContent = c.boolVal("block_adult_content") ?: current.blockAdultContent,
                    blockAdsTrackers = c.boolVal("block_ads_trackers") ?: current.blockAdsTrackers,
                    autoUpdate = c.boolVal("auto_update") ?: current.autoUpdate,
                    wifiOnly = c.boolVal("wifi_only") ?: current.wifiOnly,
                    dnsCacheEnabled = c.boolVal("dns_cache_enabled") ?: current.dnsCacheEnabled,
                    lastUpdateTimestamp = c.longVal("last_update_timestamp") ?: current.lastUpdateTimestamp,
                    primaryUpstream = c.str("primary_upstream") ?: current.primaryUpstream,
                    secondaryUpstream = c.str("secondary_upstream") ?: current.secondaryUpstream,
                    customUpstreamEndpoint = c.str("custom_upstream_endpoint") ?: current.customUpstreamEndpoint,
                    upstreamProtocol = c.str("upstream_protocol") ?: current.upstreamProtocol,
                    safeSearchEnabled = c.boolVal("safe_search_enabled") ?: current.safeSearchEnabled,
                    youtubeRestrictedEnabled = c.boolVal("youtube_restricted_enabled") ?: current.youtubeRestrictedEnabled,
                    blockYoutubeShorts = c.boolVal("block_youtube_shorts") ?: current.blockYoutubeShorts
                )
            )
        }

        // 6. Focus State
        (snapshot["focus_state"] as? JsonObject)?.let { f ->
            db.focusStateDao().upsert(
                FocusStateEntity(
                    id = 1,
                    isActive = f.boolVal("is_active") ?: false,
                    startedAtMs = f.longVal("started_at_ms") ?: 0L,
                    endsAtMs = f.longVal("ends_at_ms") ?: 0L,
                    durationMinutes = f.intVal("duration_minutes") ?: 45,
                    label = f.str("label") ?: "Deep Focus"
                )
            )
        }

        // 7. 30-day Domain Change Requests
        (snapshot["domain_change_requests"] as? JsonArray)?.let { arr ->
            val remote = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val reqId = obj.str("request_id") ?: return@mapNotNull null
                val domain = obj.str("normalized_domain") ?: return@mapNotNull null
                DomainChangeRequestEntity(
                    requestId = reqId,
                    normalizedDomain = domain,
                    operation = obj.str("operation") ?: "REMOVE_BLOCK",
                    createdAtEpochMillis = obj.longVal("created_at_epoch_millis") ?: System.currentTimeMillis(),
                    effectiveAtEpochMillis = obj.longVal("effective_at_epoch_millis") ?: System.currentTimeMillis(),
                    status = obj.str("status") ?: "PENDING",
                    createdTimeZoneId = obj.str("created_timezone_id") ?: java.util.TimeZone.getDefault().id,
                    lastEvaluatedAtEpochMillis = obj.longVal("last_evaluated_at_epoch_millis") ?: System.currentTimeMillis()
                )
            }
            if (remote.isNotEmpty()) {
                db.domainChangeRequestDao().clearAll()
                db.domainChangeRequestDao().insertAll(remote)
            }
        }

        // 8. Strict Mode Config
        (snapshot["strict_mode_config"] as? JsonObject)?.let { s ->
            val cur = db.strictModeConfigDao().getConfig() ?: StrictModeConfigEntity()
            db.strictModeConfigDao().insertOrUpdate(
                cur.copy(
                    id = 1,
                    isEnabled = s.boolVal("is_enabled") ?: cur.isEnabled,
                    passcodeHash = s.str("passcode_hash") ?: cur.passcodeHash,
                    passcodeSalt = s.str("passcode_salt") ?: cur.passcodeSalt,
                    unlockDelayMinutes = s.intVal("unlock_delay_minutes") ?: cur.unlockDelayMinutes,
                    unlockRequestTimestamp = s.longVal("unlock_request_timestamp") ?: cur.unlockRequestTimestamp,
                    temporaryUnlockUntil = s.longVal("temporary_unlock_until") ?: cur.temporaryUnlockUntil
                )
            )
        }
    }

    companion object {
        @Volatile
        private var INSTANCE: SyncManager? = null

        fun getInstance(context: Context): SyncManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: SyncManager(context).also { INSTANCE = it }
            }
        }
    }
}
