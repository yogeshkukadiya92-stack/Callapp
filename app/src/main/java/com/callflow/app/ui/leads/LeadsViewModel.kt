package com.callflow.app.ui.leads

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.callflow.app.core.model.CreateLeadResult
import com.callflow.app.core.model.Lead
import com.callflow.app.core.model.NewLead
import com.callflow.app.core.model.TimelineItem
import com.callflow.app.core.model.LeadCallStats
import com.callflow.app.domain.repository.LeadRepository
import com.callflow.app.domain.usecase.PrioritizeCallingQueue
import com.callflow.app.data.remote.IntroductionStatusDto
import com.callflow.app.data.remote.defaultIntroductionStatuses
import com.callflow.app.data.remote.IntroductionInvitationDto
import com.callflow.app.data.remote.IntroductionConfirmationRequest
import com.callflow.app.data.remote.CallFlowApi
import com.callflow.app.data.remote.EngagementConfigResponse
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import com.callflow.app.core.model.CallRecord

data class LeadsUiState(
    val statusOptions: List<IntroductionStatusDto> = defaultIntroductionStatuses(),
    val invitations: List<IntroductionInvitationDto> = emptyList(),
    val selectedSession: String = "ALL",
    val selectedConfirmation: String = "ALL",
    val confirmedCount: Int = 0,
    val invitationError: String? = null,
    val query: String = "",
    val selectedFilter: String = "ALL",
    val leads: List<Lead> = emptyList(),
    val matchingLeadCount: Int = 0,
    val totalLeads: Int = 0,
    val newLeads: Int = 0,
    val stageCounts: Map<String, Int> = emptyMap(),
    val callStatusFilters: List<Pair<String, String>> = callStatusOptions(emptyList(), emptyList()),
    val statusFilterCounts: Map<String, Int> = emptyMap(),
    val latestCallOutcomes: Map<String, com.callflow.app.data.local.LeadCallOutcome> = emptyMap(),
    val startDate: LocalDate? = null,
    val endDate: LocalDate? = null,
    val dateMode: LeadDateMode = LeadDateMode.NONE,
    val selectedSource: String = "ALL",
    val selectedQuality: String = "ALL",
    val selectedCity: String = "ALL",
    val selectedScore: String = "ALL",
    val selectedCallability: String = "ALL",
    val selectedDuplicates: String = "ALL",
    val selectedContactStatus: String = "ALL",
    val selectedSort: String = "PRIORITY",
    val sources: List<String> = emptyList(),
    val qualities: List<String> = emptyList(),
    val cities: List<String> = emptyList(),
    val activeFilterCount: Int = 0,
    val contactStats: Map<String, LeadCallStats> = emptyMap(),
    val neverContacted: Int = 0,
    val overdue: Int = 0,
    val tab: LeadTab = LeadTab.DUE,
    val dueCount: Int = 0,
    val scheduledCount: Int = 0,
    val allCount: Int = 0,
    val selectedStatuses: Set<String> = emptySet(),
    val selectedTags: Set<String> = emptySet(),
    val allTags: List<String> = emptyList(),
    val statusChoices: List<Pair<String, String>> = emptyList(),
    val fieldFilters: Map<String, String> = emptyMap(),
    val notContactedOnly: Boolean = false,
)

enum class LeadTab { DUE, SCHEDULED, ALL }

/** Text fields shown on the full-screen Leads filter page. */
val leadFieldFilterKeys = listOf("First Name", "Last Name", "Phone Number", "Serial Number", "Company Name", "Email", "City", "State", "Source", "Interest")

internal fun Lead.fieldValue(key: String): String? = when (key) {
    "First Name" -> name.trim().substringBefore(' ')
    "Last Name" -> name.trim().substringAfter(' ', "")
    "Phone Number" -> "$displayPhone $normalizedPhone"
    "Serial Number" -> serverId
    "Company Name" -> company
    "Email" -> email
    "City" -> city
    "State" -> state
    "Source" -> (sourceDetails + listOfNotNull(campaignId)).joinToString(" ")
    "Interest" -> interest
    else -> null
}

internal fun Lead.leadTab(now: java.time.Instant, zone: ZoneId = ZoneId.systemDefault()): LeadTab? {
    val due = nextFollowUpAt ?: return null
    val endOfToday = now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant()
    return if (due.isBefore(endOfToday)) LeadTab.DUE else LeadTab.SCHEDULED
}

enum class LeadDateMode { NONE, TODAY, YESTERDAY, CUSTOM }

private data class LeadFilters(
    val session: String = "ALL",
    val confirmation: String = "ALL",
    val stage: String = "ALL",
    val startDate: LocalDate? = null,
    val endDate: LocalDate? = null,
    val dateMode: LeadDateMode = LeadDateMode.NONE,
    val source: String = "ALL",
    val quality: String = "ALL",
    val city: String = "ALL",
    val score: String = "ALL",
    val callability: String = "ALL",
    val duplicates: String = "ALL",
    val contactStatus: String = "ALL",
    val sort: String = "PRIORITY",
    val tab: LeadTab = LeadTab.DUE,
    val statuses: Set<String> = emptySet(),
    val tags: Set<String> = emptySet(),
    val fields: Map<String, String> = emptyMap(),
    val notContactedOnly: Boolean = false,
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class LeadsViewModel @Inject constructor(private val repository: LeadRepository, prioritize: PrioritizeCallingQueue, private val api: CallFlowApi, private val callRepository: com.callflow.app.data.repository.OfflineCallRepository) : ViewModel() {
    val manualCallSaving = MutableStateFlow(false)
    val manualCallError = MutableStateFlow<String?>(null)
    fun clearManualCallError() { manualCallError.value = null }
    fun recordExternalCall(lead: Lead, status: com.callflow.app.core.model.DispositionOption, note: String, followUpAt: java.time.Instant?, onSaved: () -> Unit) {
        if (manualCallSaving.value) return
        manualCallSaving.value = true
        manualCallError.value = null
        viewModelScope.launch {
            callRepository.recordExternalCall(lead, status, note, followUpAt).fold(
                onSuccess = { manualCallSaving.value = false; onSaved() },
                onFailure = { manualCallSaving.value = false; manualCallError.value = it.message ?: "Could not save call update. Please retry." },
            )
        }
    }
    private val statusOptions = MutableStateFlow(defaultIntroductionStatuses())
    private val invitations = MutableStateFlow<List<IntroductionInvitationDto>>(emptyList())
    private val invitationError = MutableStateFlow<String?>(null)
    private val invitationState = combine(invitations, invitationError, statusOptions) { rows, error, options -> Triple(rows, error, options) }
    init { refreshInvitations() }
    fun refreshInvitations() { viewModelScope.launch {
        runCatching { api.introductionInvitations() }.onSuccess { statusOptions.value = it.statusOptions; invitations.value = it.invitations; invitationError.value = null }
            .onFailure { invitationError.value = introductionSessionError(it) }
    } }
    fun setSession(value: String) { filters.value = filters.value.copy(session = value) }
    fun setConfirmation(value: String) { filters.value = filters.value.copy(confirmation = value) }
    private val query = MutableStateFlow("")
    // Text input must update immediately; only expensive result filtering is debounced.
    val searchQuery: StateFlow<String> = query.asStateFlow()
    private val filters = MutableStateFlow(LeadFilters())
    private val leadStatusSource = combine(repository.observeAllAssignedLeads(), callRepository.observeLatestLeadCallOutcomes(), callRepository.observeDispositions()) { leads, outcomes, dispositions ->
        Triple(leads, outcomes.associateBy { it.leadId }, callStatusOptions(dispositions, outcomes))
    }
    val state: StateFlow<LeadsUiState> = combine(leadStatusSource, repository.observeCallStats(), query.debounce(180), filters, invitationState) { leadData, callStats, q, filter, invitationData ->
        val (source, outcomes, callFilters) = leadData
        val (invites, inviteError, options) = invitationData
        val prioritized = prioritize(source) + source.filter(Lead::doNotCall).sortedByDescending(Lead::updatedAt)
        val now = java.time.Instant.now()
        val matches = prioritized.asSequence()
            .filter { lead -> filter.statuses.isEmpty() || filter.statuses.any { matchesLeadStatus(lead, outcomes[lead.id], it) } }
            .filter { lead -> filter.tags.isEmpty() || lead.tags.any { tag -> filter.tags.any { it.equals(tag, true) } } }
            .filter { lead -> filter.fields.all { (key, value) -> value.isBlank() || lead.fieldValue(key)?.contains(value.trim(), ignoreCase = true) == true } }
            .filter { lead -> !filter.notContactedOnly || (callStats[lead.id]?.attempts ?: 0) == 0 }
            .filter { lead -> q.isBlank() || listOf(lead.name, lead.displayPhone, lead.company.orEmpty(), lead.city.orEmpty(), lead.campaignId.orEmpty(), lead.quality.orEmpty(), lead.score.toString()).any { it.contains(q, ignoreCase = true) } }
            .filter { lead -> lead.receivedInRange(filter.startDate, filter.endDate) }
            .filter { lead -> matchesLeadStatus(lead, outcomes[lead.id], filter.stage) }
            .filter { lead -> matchesIntroductionInvitation(lead.id, invites, filter.session, filter.confirmation) }
            .filter { filter.source == "ALL" || it.campaignId.equals(filter.source, true) }
            .filter { filter.quality == "ALL" || it.quality.equals(filter.quality, true) }
            .filter { filter.city == "ALL" || it.city.equals(filter.city, true) }
            .filter { it.matchesScore(filter.score) }
            .filter { filter.callability == "ALL" || filter.callability == "CALLABLE" && !it.doNotCall || filter.callability == "DNC" && it.doNotCall }
            .filter { filter.duplicates == "ALL" || filter.duplicates == "UNIQUE" && it.duplicateCount <= 1 || filter.duplicates == "DUPLICATE" && it.duplicateCount > 1 }
            .filter { lead -> lead.matchesContactStatus(filter.contactStatus, callStats[lead.id], java.time.Instant.now()) }
            .toMutableList()
        val tabCounts = matches.groupingBy { it.leadTab(now) }.eachCount()
        val filtered = if (filter.tab == LeadTab.ALL) matches
            else matches.filterTo(mutableListOf()) { it.leadTab(now) == filter.tab }
        when (filter.sort) {
            "NEWEST" -> filtered.sortByDescending(Lead::updatedAt)
            "OLDEST" -> filtered.sortBy(Lead::updatedAt)
            "SCORE_HIGH" -> filtered.sortByDescending(Lead::score)
            "SCORE_LOW" -> filtered.sortBy(Lead::score)
            "NAME" -> filtered.sortBy { it.name.lowercase() }
            "LAST_CONTACT" -> filtered.sortByDescending { callStats[it.id]?.lastContactedAt ?: java.time.Instant.EPOCH }
        }
        val activeCount = listOf(filter.session, filter.confirmation, filter.stage, filter.source, filter.quality, filter.city, filter.score, filter.callability, filter.duplicates, filter.contactStatus).count { it != "ALL" } +
            (if (filter.dateMode != LeadDateMode.NONE) 1 else 0) + (if (filter.sort != "PRIORITY") 1 else 0) +
            (if (filter.statuses.isNotEmpty()) 1 else 0) + (if (filter.tags.isNotEmpty()) 1 else 0) + filter.fields.values.count(String::isNotBlank) + (if (filter.notContactedOnly) 1 else 0)
        if (filter.tab == LeadTab.DUE) filtered.sortBy { it.nextFollowUpAt ?: java.time.Instant.MAX }
        if (filter.tab == LeadTab.SCHEDULED) filtered.sortBy { it.nextFollowUpAt ?: java.time.Instant.MAX }
        val todayStart = java.time.Instant.now().atZone(ZoneId.systemDefault()).toLocalDate().atStartOfDay(ZoneId.systemDefault()).toInstant()
        LeadsUiState(
            callStatusFilters = callFilters, latestCallOutcomes = outcomes,
            statusFilterCounts = (listOf("ALL", "NEW", "OLD") + source.map { it.stageId } + callFilters.map { it.first }).distinct().associateWith { selected ->
                source.count { lead -> matchesLeadStatus(lead, outcomes[lead.id], selected) && lead.receivedInRange(filter.startDate, filter.endDate) }
            },
            statusOptions = options, invitations = invites, selectedSession = filter.session, selectedConfirmation = filter.confirmation, invitationError = inviteError,
            confirmedCount = confirmedIntroductionLeadCount(filtered.map { it.id }, invites, options, filter.session),
            query = q, selectedFilter = filter.stage, leads = filtered.take(500), matchingLeadCount = filtered.size, totalLeads = source.size, newLeads = source.count(Lead::isNew), stageCounts = source.groupingBy { it.stageId }.eachCount(),
            startDate = filter.startDate, endDate = filter.endDate, dateMode = filter.dateMode, selectedSource = filter.source, selectedQuality = filter.quality, selectedCity = filter.city,
            selectedScore = filter.score, selectedCallability = filter.callability, selectedDuplicates = filter.duplicates, selectedContactStatus = filter.contactStatus, selectedSort = filter.sort,
            sources = source.mapNotNull(Lead::campaignId).filter(String::isNotBlank).distinct().sorted(), qualities = source.mapNotNull(Lead::quality).filter(String::isNotBlank).distinct().sorted(),
            cities = source.mapNotNull(Lead::city).filter(String::isNotBlank).distinct().sorted(), activeFilterCount = activeCount, contactStats = callStats,
            tab = filter.tab, dueCount = tabCounts[LeadTab.DUE] ?: 0, scheduledCount = tabCounts[LeadTab.SCHEDULED] ?: 0, allCount = matches.size,
            selectedStatuses = filter.statuses, selectedTags = filter.tags, allTags = source.flatMap(Lead::tags).filter(String::isNotBlank).distinctBy { it.lowercase() }.sortedBy { it.lowercase() },
            statusChoices = (source.map { it.stageId }.filter(String::isNotBlank).distinct().sorted().map { it to it.displayStageLabel() } + callFilters).distinctBy { it.first.uppercase() },
            fieldFilters = filter.fields, notContactedOnly = filter.notContactedOnly,
            neverContacted = source.count { (callStats[it.id]?.attempts ?: 0) == 0 }, overdue = source.count { it.nextFollowUpAt?.isBefore(todayStart) == true },
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0), LeadsUiState())
    fun setQuery(value: String) { query.value = value }
    // Status counts ignore the Due/Scheduled tabs, so picking a status must show the full list;
    // otherwise e.g. "New leads (5)" opens on Due, where leads without a follow-up never appear.
    fun setFilter(value: String) { filters.value = filters.value.copy(stage = value, tab = if (value == "ALL") filters.value.tab else LeadTab.ALL) }
    fun setSource(value: String) { filters.value = filters.value.copy(source = value) }
    fun setQuality(value: String) { filters.value = filters.value.copy(quality = value) }
    fun setCity(value: String) { filters.value = filters.value.copy(city = value) }
    fun setScore(value: String) { filters.value = filters.value.copy(score = value) }
    fun setCallability(value: String) { filters.value = filters.value.copy(callability = value) }
    fun setDuplicates(value: String) { filters.value = filters.value.copy(duplicates = value) }
    fun setContactStatus(value: String) { filters.value = filters.value.copy(contactStatus = value) }
    fun setSort(value: String) { filters.value = filters.value.copy(sort = value) }
    fun setTodayDateFilter(today: LocalDate = LocalDate.now()) {
        filters.value = filters.value.copy(tab = LeadTab.ALL, startDate = today, endDate = today, dateMode = LeadDateMode.TODAY)
    }
    fun setYesterdayDateFilter(today: LocalDate = LocalDate.now()) {
        val yesterday = today.minusDays(1)
        filters.value = filters.value.copy(tab = LeadTab.ALL, startDate = yesterday, endDate = yesterday, dateMode = LeadDateMode.YESTERDAY)
    }
    fun setCustomDateRange(startDate: LocalDate, endDate: LocalDate) {
        val (from, to) = normalizedDateRange(startDate, endDate)
        filters.value = filters.value.copy(tab = LeadTab.ALL, startDate = from, endDate = to, dateMode = LeadDateMode.CUSTOM)
    }
    fun clearDateFilter() { filters.value = filters.value.copy(startDate = null, endDate = null, dateMode = LeadDateMode.NONE) }
    fun clearAllFilters() { filters.value = LeadFilters(tab = filters.value.tab) }
    fun addLead(name: String, phone: String, company: String, city: String, onResult: (String?) -> Unit) { viewModelScope.launch {
        val result = runCatching { repository.createLead(com.callflow.app.core.model.NewLead(name.trim(), phone.trim(), company.trim().ifBlank { null }, city.trim().ifBlank { null })) }
        onResult(when (val value = result.getOrNull()) {
            is com.callflow.app.core.model.CreateLeadResult.Created -> null
            is com.callflow.app.core.model.CreateLeadResult.Duplicate -> "This number already belongs to ${value.existing.name}"
            is com.callflow.app.core.model.CreateLeadResult.Invalid -> value.reason
            null -> result.exceptionOrNull()?.message ?: "Could not add lead"
        })
    } }
    fun setTab(value: LeadTab) { filters.value = filters.value.copy(tab = value) }
    fun setStatuses(value: Set<String>) { filters.value = filters.value.copy(statuses = value) }
    fun setTags(value: Set<String>) { filters.value = filters.value.copy(tags = value) }
    fun setFieldFilter(key: String, value: String) { filters.value = filters.value.copy(fields = filters.value.fields + (key to value)) }
    fun setNotContactedOnly(value: Boolean) { filters.value = filters.value.copy(notContactedOnly = value) }
}

internal fun String.displayStageLabel() = replace('_', ' ').replace('-', ' ').lowercase().split(' ').filter(String::isNotBlank).joinToString(" ") { it.replaceFirstChar(Char::uppercase) }

private fun Lead.isNew() = stageId.contains("new", ignoreCase = true)
private fun Lead.matchesScore(filter: String) = when (filter) {
    "0-25" -> score in 0..25
    "26-50" -> score in 26..50
    "51-75" -> score in 51..75
    "76-100" -> score >= 76
    else -> true
}

private fun Lead.matchesContactStatus(filter: String, stats: LeadCallStats?, now: java.time.Instant): Boolean = when (filter) {
    "NEVER_CONTACTED" -> (stats?.attempts ?: 0) == 0
    "CONTACTED" -> (stats?.attempts ?: 0) > 0
    "CONNECTED" -> (stats?.connected ?: 0) > 0
    "NEVER_CONNECTED" -> (stats?.attempts ?: 0) > 0 && (stats?.connected ?: 0) == 0
    "DUE" -> nextFollowUpAt?.let { !it.isAfter(now) } == true
    "OVERDUE" -> nextFollowUpAt?.isBefore(now.atZone(ZoneId.systemDefault()).toLocalDate().atStartOfDay(ZoneId.systemDefault()).toInstant()) == true
    else -> true
}

internal fun filterLeadsByDate(leads: List<Lead>, startDate: LocalDate?, endDate: LocalDate?, zoneId: ZoneId = ZoneId.systemDefault()): List<Lead> {
    if (startDate == null && endDate == null) return leads
    return leads.filter { it.receivedInRange(startDate, endDate, zoneId) }
}

internal fun normalizedDateRange(startDate: LocalDate, endDate: LocalDate): Pair<LocalDate, LocalDate> =
    minOf(startDate, endDate) to maxOf(startDate, endDate)

data class LeadDetailUiState(
    val lead: Lead? = null,
    val timeline: List<TimelineItem> = emptyList(),
    val stats: LeadCallStats = LeadCallStats(""),
    val statusOptions: List<IntroductionStatusDto> = defaultIntroductionStatuses(),
    val invitations: List<IntroductionInvitationDto> = emptyList(),
    val invitationError: String? = null,
    val confirmationSaving: Boolean = false,
    val engagement: EngagementConfigResponse? = null,
    val loading: Boolean = true,
    val engagementLoading: Boolean = true,
    val pendingHandover: Boolean = false,
    val handoverSaving: Boolean = false,
    val handoverError: String? = null,
    val noteSaving: Boolean = false,
    val noteError: String? = null,
)

@HiltViewModel
class LeadDetailViewModel @Inject constructor(savedStateHandle: SavedStateHandle, private val repository: LeadRepository, private val api: CallFlowApi) : ViewModel() {
    private val id: String = checkNotNull(savedStateHandle["leadId"])
    private val engagement = MutableStateFlow<EngagementConfigResponse?>(null)
    private val engagementAttempted = MutableStateFlow(false)
    private val handoverSaving = MutableStateFlow(false)
    private val handoverError = MutableStateFlow<String?>(null)
    private val noteSaving = MutableStateFlow(false)
    private val noteError = MutableStateFlow<String?>(null)
    private val baseState = combine(repository.observeLead(id), repository.observeTimeline(id), repository.observeCallStats(id), engagement, engagementAttempted) { lead, timeline, stats, config, attempted ->
        val latestHandover = timeline.filter { it.title == "Lead handover" }.maxByOrNull(TimelineItem::occurredAt)
        val latestAck = timeline.filter { it.title == "Handover accepted" }.maxByOrNull(TimelineItem::occurredAt)
        LeadDetailUiState(lead = lead, timeline = timeline, stats = stats, engagement = config, loading = false, engagementLoading = !attempted, pendingHandover = latestHandover != null && (latestAck == null || latestAck.occurredAt.isBefore(latestHandover.occurredAt)))
    }
    private val detailState = combine(baseState, handoverSaving, handoverError, noteSaving, noteError) { base, saving, error, nSaving, nError ->
        base.copy(handoverSaving = saving, handoverError = error, noteSaving = nSaving, noteError = nError)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0), LeadDetailUiState())
    private val statusOptions = MutableStateFlow(defaultIntroductionStatuses())
    private val invitations = MutableStateFlow<List<IntroductionInvitationDto>>(emptyList())
    private val invitationError = MutableStateFlow<String?>(null)
    private val confirmationSaving = MutableStateFlow(false)
    val state = combine(detailState, invitations, invitationError, confirmationSaving, statusOptions) { base, rows, error, saving, options ->
        base.copy(statusOptions = options, invitations = rows, invitationError = error, confirmationSaving = saving)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0), LeadDetailUiState())
    init { refreshEngagement(); refreshInvitations() }
    fun refreshInvitations() { viewModelScope.launch {
        runCatching { api.introductionInvitations() }.onSuccess { statusOptions.value = it.statusOptions; invitations.value = it.invitations.filter { row -> row.leadId == id }; invitationError.value = null }
            .onFailure { invitationError.value = introductionSessionError(it) }
    } }
    fun confirmIntroduction(registrationId: String, status: String) {
        if (confirmationSaving.value) return
        confirmationSaving.value = true
        viewModelScope.launch {
            runCatching { api.confirmIntroduction(IntroductionConfirmationRequest(id, registrationId, status)) }
                .onSuccess { statusOptions.value = it.statusOptions; invitations.value = it.invitations.filter { row -> row.leadId == id }; invitationError.value = null }
                .onFailure { invitationError.value = "Confirmation was not saved. Connect and retry." }
            confirmationSaving.value = false
        }
    }
    fun refreshEngagement() { engagementAttempted.value = false; viewModelScope.launch { runCatching { api.engagementConfig() }.onSuccess { engagement.value = it }; engagementAttempted.value = true } }
    fun acknowledgeHandover() {
        if (handoverSaving.value) return
        handoverSaving.value = true
        handoverError.value = null
        viewModelScope.launch { repository.acknowledgeHandover(id).fold(onSuccess = { handoverSaving.value = false }, onFailure = { handoverSaving.value = false; handoverError.value = it.message ?: "Could not confirm handover" }) }
    }
    fun addNote(body: String, onDone: () -> Unit = {}) {
        val clean = body.trim()
        if (clean.isBlank() || noteSaving.value) return
        noteSaving.value = true
        noteError.value = null
        viewModelScope.launch {
            repository.addNote(id, clean).fold(
                onSuccess = {
                    noteSaving.value = false
                    onDone()
                },
                onFailure = {
                    noteSaving.value = false
                    noteError.value = it.message ?: "Could not save note"
                }
            )
        }
    }
}

internal fun matchesIntroductionInvitation(leadId: String, invitations: List<IntroductionInvitationDto>, session: String, status: String): Boolean =
    if (session == "ALL" && status == "ALL") true else invitations.any {
        it.leadId == leadId && (session == "ALL" || it.sessionId == session) && (status == "ALL" || it.status == status)
    }

private fun introductionSessionError(error: Throwable): String =
    if (error is retrofit2.HttpException && error.code() == 409) "Introduction sessions are not connected for this company workspace."
    else "Could not load session confirmations. Connect and retry."

internal fun confirmedIntroductionLeadCount(leadIds: List<String>, invitations: List<IntroductionInvitationDto>, options: List<IntroductionStatusDto>, session: String): Int {
    val confirmedStatuses = options.filter { it.isConfirmed }.map { it.id }.toSet()
    val confirmedLeads = invitations.filter { (session == "ALL" || it.sessionId == session) && it.status in confirmedStatuses }.map { it.leadId }.toSet()
    return leadIds.distinct().count { it in confirmedLeads }
}


internal fun importedContactsInRange(
    calls: List<CallRecord>, start: LocalDate?, end: LocalDate?, query: String,
    visiblePhones: Set<String>, zone: ZoneId = ZoneId.systemDefault(),
): List<CallRecord> {
    if (start == null || end == null) return emptyList()
    val digits = query.filter(Char::isDigit)
    return calls.asSequence().filter { call ->
        call.startedAt.atZone(zone).toLocalDate() in start..end &&
            call.phone.takeLast(10) !in visiblePhones &&
            (query.isBlank() || (digits.isNotEmpty() && digits.length == query.count { it.isLetterOrDigit() } && call.phone.contains(digits)))
    }.sortedByDescending { it.startedAt }.distinctBy { it.phone.takeLast(10) }.toList()
}
