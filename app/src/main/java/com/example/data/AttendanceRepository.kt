package com.example.data

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.R
import com.example.system.SyncScheduler
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.firestoreSettings
import com.google.firebase.firestore.persistentCacheSettings
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

object FirestoreProvider {
    @Volatile
    private var configured = false

    fun getInstance(context: Context): FirebaseFirestore {
        val appContext = context.applicationContext
        val databaseId = appContext.getString(R.string.firestore_database_id)
        val db = FirebaseFirestore.getInstance(databaseId)
        if (!configured) {
            synchronized(this) {
                if (!configured) {
                    try {
                        val settings = firestoreSettings {
                            setLocalCacheSettings(
                                persistentCacheSettings {
                                    setSizeBytes(FirebaseFirestoreSettings.CACHE_SIZE_UNLIMITED)
                                }
                            )
                        }
                        db.firestoreSettings = settings
                    } catch (e: IllegalStateException) {
                        // Settings already initialized; persistent disk cache is enabled by default on Android
                        Log.d("FirestoreProvider", "Firestore settings already configured")
                    }
                    configured = true
                }
            }
        }
        return db
    }
}

class AttendanceRepository(
    private val db: FirebaseFirestore,
    private val appContext: Context,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        db = FirestoreProvider.getInstance(context.applicationContext),
        appContext = context.applicationContext
    )

    private val _hasPendingWrites = MutableStateFlow(false)
    val hasPendingWrites: StateFlow<Boolean> = _hasPendingWrites.asStateFlow()

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    // --- STUDENT OBSERVABLE FLOWS ---

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    _hasPendingWrites.value = snapshot.metadata.hasPendingWrites()
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            UserProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.GET, path, userId)
                    throw error
                }
        )
    }

    fun observeAttendance(userId: String): Flow<List<AttendanceRecord>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "users/$userId/attendance"
        emitAll(
            db.collection("users").document(userId).collection("attendance")
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    if (snapshot.metadata.hasPendingWrites()) {
                        _hasPendingWrites.value = true
                    }
                    snapshot.toObjects(
                        AttendanceRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.dateKey }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    fun observePeriodBlocks(userId: String): Flow<List<AttendancePeriodBlock>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "users/$userId/attendance_periods"
        emitAll(
            db.collection("users").document(userId).collection("attendance_periods")
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    snapshot.toObjects(
                        AttendancePeriodBlock::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.endDate }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    fun observeAllStudentTrendSummaries(): Flow<List<StudentTrendSummary>> = flow {
        val uid = requireUserId()
        val path = "student_trend_summaries"
        emitAll(
            db.collection("student_trend_summaries")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        StudentTrendSummary::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observePublishedNotices(): Flow<List<Notice>> = flow {
        val uid = requireUserId()
        val path = "notices"
        emitAll(
            db.collection("notices")
                .whereEqualTo("published", true)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Notice::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observePublishedTerms(): Flow<List<AcademicTerm>> = flow {
        val uid = requireUserId()
        val path = "academic_terms"
        emitAll(
            db.collection("academic_terms")
                .whereEqualTo("published", true)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        AcademicTerm::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.startDate }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observePublishedCalendarEvents(): Flow<List<CalendarEvent>> = flow {
        val uid = requireUserId()
        val path = "calendar_events"
        emitAll(
            db.collection("calendar_events")
                .whereEqualTo("published", true)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CalendarEvent::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.dateKey }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observeAppSettings(): Flow<AppSettings> = flow {
        val uid = requireUserId()
        val path = "app_settings/global"
        emitAll(
            db.collection("app_settings").document("global")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        AppSettings::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ) ?: AppSettings()
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.GET, path, uid)
                    throw error
                }
        )
    }

    fun observeCommunityStats(): Flow<CommunityStats> = flow {
        val uid = requireUserId()
        val path = "app_stats/community"
        emitAll(
            db.collection("app_stats").document("community")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        CommunityStats::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ) ?: CommunityStats()
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.GET, path, uid)
                    throw error
                }
        )
    }

    fun observeBroadcastNotifications(): Flow<List<BroadcastNotification>> = flow {
        val uid = requireUserId()
        val path = "broadcast_notifications"
        emitAll(
            db.collection("broadcast_notifications")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        BroadcastNotification::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observeAcademicCatalog(): Flow<AcademicCatalog> = flow {
        val uid = requireUserId()
        val path = "app_config/academic_catalog"
        emitAll(
            db.collection("app_config").document("academic_catalog")
                .snapshots()
                .map { snapshot ->
                    val doc = if (snapshot.exists()) {
                        snapshot.toObject(
                            AcademicCatalogDoc::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else null
                    doc?.toCatalog() ?: AcademicCatalog.defaultCatalog()
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.GET, path, uid)
                    throw error
                }
        )
    }

    fun observePersonalMarkers(userId: String): Flow<List<PersonalAcademicMarker>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "users/$userId/personal_markers"
        emitAll(
            db.collection("users").document(userId).collection("personal_markers")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        PersonalAcademicMarker::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.dateKey }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    fun observeUserFeedbackReports(userId: String): Flow<List<FeedbackReport>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "feedback"
        emitAll(
            db.collection("feedback")
                .whereEqualTo("userId", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        FeedbackReport::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt?.seconds ?: it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    suspend fun saveAcademicCatalog(catalog: AcademicCatalog): Result<Unit> {
        val path = "app_config/academic_catalog"
        return try {
            requireUserId()
            val (subjectsJson, classesJson) = catalog.toFirestoreJsonPair()
            require(subjectsJson.length <= 40_000) { "Subject list is too large" }
            require(classesJson.length <= 20_000) { "Class list is too large" }
            val ref = db.collection("app_config").document("academic_catalog")
            val exists = runCatching { withTimeoutOrNull(3_000L) { ref.get().await().exists() } ?: false }.getOrDefault(false)
            val payload = mapOf(
                "streamSubjectBucketsJson" to subjectsJson,
                "gradeStreamClassesJson" to classesJson,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (exists) {
                ref.update(payload).awaitOfflineAware()
            } else {
                ref.set(payload).awaitOfflineAware()
            }
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // --- ADMIN OBSERVABLE FLOWS (CALLED ONLY WHEN VERIFIED ADMIN) ---

    fun observeAllStudentsAdmin(): Flow<List<UserProfile>> = flow {
        val uid = requireUserId()
        val path = "users"
        emitAll(
            db.collection("users")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        UserProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.fullName.lowercase() }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observeAllNoticesAdmin(): Flow<List<Notice>> = flow {
        val uid = requireUserId()
        val path = "notices"
        emitAll(
            db.collection("notices")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Notice::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observeAllFeedbackAdmin(): Flow<List<FeedbackReport>> = flow {
        val uid = requireUserId()
        val path = "feedback"
        emitAll(
            db.collection("feedback")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        FeedbackReport::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    // --- STUDENT FEEDBACK SUBMISSIONS ---

    suspend fun submitFeedback(
        userId: String,
        userName: String,
        userEmail: String,
        className: String?,
        type: FeedbackType,
        title: String,
        message: String,
        appVersion: String
    ): Result<Unit> {
        val docRef = db.collection("feedback").document()
        val path = docRef.path
        return try {
            requireUserId()
            val cleanTitle = title.trim().take(120)
            val cleanMessage = message.trim().take(1500)
            require(cleanTitle.isNotEmpty()) { "Please enter a short summary" }
            require(cleanMessage.isNotEmpty()) { "Please describe the bug or suggestion" }
            val cleanName = userName.trim().ifEmpty { "Student" }.take(100)
            val cleanEmail = userEmail.trim().ifEmpty { "student@80endance.app" }.take(120)
            val cleanClass = className?.trim()?.take(20)?.ifEmpty { null }
            val cleanVersion = appVersion.trim().ifEmpty { "1.0" }.take(40)

            val payload = mapOf(
                "userId" to userId,
                "userName" to cleanName,
                "userEmail" to cleanEmail,
                "className" to cleanClass,
                "type" to type.raw,
                "title" to cleanTitle,
                "message" to cleanMessage,
                "appVersion" to cleanVersion,
                "status" to FeedbackStatus.OPEN.raw,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            docRef.set(payload).awaitOfflineAware()
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateFeedbackStatus(feedbackId: String, status: FeedbackStatus): Result<Unit> {
        val path = "feedback/$feedbackId"
        return try {
            requireUserId()
            db.collection("feedback").document(feedbackId).update(
                mapOf(
                    "status" to status.raw,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).awaitOfflineAware()
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteFeedback(feedbackId: String): Result<Unit> {
        val path = "feedback/$feedbackId"
        return try {
            requireUserId()
            db.collection("feedback").document(feedbackId).delete().awaitOfflineAware()
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- PROFILE MUTATIONS ---

    suspend fun saveUserProfile(
        targetUserId: String,
        firstName: String,
        lastName: String,
        nickname: String?,
        email: String,
        schoolName: String,
        grade: String,
        alStream: String,
        className: String,
        alExamYear: Int,
        subjects: List<String>,
        reminderEnabled: Boolean,
        reminderHour: Int,
        reminderMinute: Int,
        countExcusedAsPresent: Boolean,
        priorPresentCount: Int,
        priorAbsentCount: Int,
        setupCompleted: Boolean,
        isExisting: Boolean,
        photoUrl: String? = null,
        baselineStartDate: String? = null,
        baselineEndDate: String? = null,
        baselinePercent: Double? = null,
        updateBaselineFields: Boolean = false
    ): Result<Unit> {
        val path = "users/$targetUserId"
        return try {
            requireUserId()
            val cleanFirst = firstName.trim().take(50)
            val cleanLast = lastName.trim().take(50)
            val cleanNick = nickname?.trim()?.take(40)?.ifEmpty { null }
            val cleanSchool = schoolName.trim().ifEmpty { AppConstants.DEFAULT_SCHOOL_NAME }.take(100)
            val cleanGrade = if (grade in AppConstants.GRADES) grade else "Grade 13"
            val cleanStream = if (alStream in AppConstants.AL_STREAMS) alStream else "Physical Science"
            val cleanClass = className.trim().take(20)
            val cleanYear = alExamYear.coerceIn(2025, 2035)
            val cleanSubjects = subjects.map { it.trim().take(60) }.filter { it.isNotEmpty() }.take(6)

            require(cleanFirst.isNotEmpty()) { "First name is required" }
            require(cleanLast.isNotEmpty()) { "Last name is required" }
            require(cleanClass.isNotEmpty()) { "Class is required" }

            val dateRegex = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
            val cleanBaseStart = baselineStartDate?.trim()?.takeIf { it.matches(dateRegex) }
            val cleanBaseEnd = baselineEndDate?.trim()?.takeIf { it.matches(dateRegex) }
            val cleanBasePct = baselinePercent?.coerceIn(0.0, 100.0)
            val hasValidBaseline = cleanBaseStart != null && cleanBaseEnd != null && cleanBaseStart <= cleanBaseEnd

            val docRef = db.collection("users").document(targetUserId)
            val shouldUpdate = isExisting || runCatching { docRef.get().await().exists() }.getOrDefault(false)

            val cleanPhotoUrl = photoUrl?.trim()?.take(500)?.ifEmpty { null }

            if (shouldUpdate) {
                val updates = buildMap<String, Any> {
                    put("firstName", cleanFirst)
                    put("lastName", cleanLast)
                    if (cleanNick != null) put("nickname", cleanNick) else put("nickname", "")
                    put("email", email.trim().take(120))
                    put("schoolName", cleanSchool)
                    put("grade", cleanGrade)
                    put("alStream", cleanStream)
                    put("className", cleanClass)
                    put("alExamYear", cleanYear)
                    put("subjects", cleanSubjects)
                    put("reminderEnabled", reminderEnabled)
                    put("reminderHour", reminderHour.coerceIn(0, 23))
                    put("reminderMinute", reminderMinute.coerceIn(0, 59))
                    put("countExcusedAsPresent", countExcusedAsPresent)
                    put("priorPresentCount", priorPresentCount.coerceIn(0, 600))
                    put("priorAbsentCount", priorAbsentCount.coerceIn(0, 600))
                    if (updateBaselineFields) {
                        if (hasValidBaseline) {
                            put("baselineStartDate", cleanBaseStart)
                            put("baselineEndDate", cleanBaseEnd)
                            if (cleanBasePct != null) {
                                put("baselinePercent", cleanBasePct)
                            } else {
                                put("baselinePercent", FieldValue.delete())
                            }
                        } else {
                            put("baselineStartDate", FieldValue.delete())
                            put("baselineEndDate", FieldValue.delete())
                            put("baselinePercent", FieldValue.delete())
                        }
                    }
                    put("setupCompleted", setupCompleted)
                    if (cleanPhotoUrl != null) put("photoUrl", cleanPhotoUrl)
                    if (targetUserId == auth.currentUser?.uid) {
                        put("appVersionName", BuildConfig.VERSION_NAME.take(40))
                        put("appVersionCode", BuildConfig.VERSION_CODE)
                    }
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.update(updates).awaitOfflineAware()
            } else {
                val createMap = mapOf(
                    "userId" to targetUserId,
                    "firstName" to cleanFirst,
                    "lastName" to cleanLast,
                    "nickname" to cleanNick,
                    "email" to email.trim().take(120),
                    "schoolName" to cleanSchool,
                    "grade" to cleanGrade,
                    "alStream" to cleanStream,
                    "className" to cleanClass,
                    "alExamYear" to cleanYear,
                    "subjects" to cleanSubjects,
                    "reminderEnabled" to reminderEnabled,
                    "reminderHour" to reminderHour.coerceIn(0, 23),
                    "reminderMinute" to reminderMinute.coerceIn(0, 59),
                    "countExcusedAsPresent" to countExcusedAsPresent,
                    "priorPresentCount" to priorPresentCount.coerceIn(0, 600),
                    "priorAbsentCount" to priorAbsentCount.coerceIn(0, 600),
                    "baselineStartDate" to if (hasValidBaseline) cleanBaseStart else null,
                    "baselineEndDate" to if (hasValidBaseline) cleanBaseEnd else null,
                    "baselinePercent" to if (hasValidBaseline) cleanBasePct else null,
                    "setupCompleted" to setupCompleted,
                    "presentCount" to 0,
                    "absentCount" to 0,
                    "medicalCount" to 0,
                    "schoolEventCount" to 0,
                    "photoUrl" to cleanPhotoUrl,
                    "appVersionName" to BuildConfig.VERSION_NAME.take(40),
                    "appVersionCode" to BuildConfig.VERSION_CODE,
                    "onlineNow" to true,
                    "lastSeenAt" to FieldValue.serverTimestamp(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(createMap).awaitOfflineAware()
                incrementCommunityAccountCountBestEffort()
            }
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun saveAttendancePercentageBaseline(
        userId: String,
        startDateKey: String,
        endDateKey: String,
        percentage: Double,
        presentDays: Int,
        absentDays: Int,
        existingRecords: List<AttendanceRecord>,
        existingPeriodBlocks: List<AttendancePeriodBlock> = emptyList()
    ): Result<Int> {
        val path = "users/$userId"
        return try {
            requireUserId()
            val dateRegex = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
            require(startDateKey.matches(dateRegex) && endDateKey.matches(dateRegex)) {
                "Choose valid start and end dates (YYYY-MM-DD)"
            }
            require(startDateKey <= endDateKey) { "End date must be on or after start date" }
            require(endDateKey <= DateUtils.todayKey()) { "End date cannot be in the future" }

            val cleanPresent = presentDays.coerceIn(0, 600)
            val cleanAbsent = absentDays.coerceIn(0, 600)
            require(cleanPresent + cleanAbsent > 0) { "Selected period must include at least 1 school day" }

            val cleanPct = percentage.coerceIn(0.0, 100.0)
            val uniqueRecords = AttendanceCalculator.deduplicateRecords(existingRecords)
            val overlappingRecords = uniqueRecords.filter {
                it.dateKey <= endDateKey
            }
            val overlappingBlocks = existingPeriodBlocks.filter {
                it.id.isNotBlank() && it.startDate <= endDateKey
            }
            val remainingBlocks = existingPeriodBlocks.filterNot { it.startDate <= endDateKey }
            val remainingRecords = uniqueRecords.filterNot { rec ->
                rec.dateKey <= endDateKey ||
                    DateUtils.isWeekend(rec.dateKey) ||
                    remainingBlocks.any { it.containsDate(rec.dateKey) }
            }

            val batch = db.batch()
            val userDocRef = db.collection("users").document(userId)
            for (rec in overlappingRecords) {
                batch.delete(userDocRef.collection("attendance").document(rec.dateKey))
            }
            for (block in overlappingBlocks) {
                batch.delete(userDocRef.collection("attendance_periods").document(block.id))
            }

            val present = (
                remainingRecords.count { it.statusEnum == AttendanceStatus.PRESENT } +
                    remainingBlocks.sumOf { it.presentDays }
                ).coerceIn(0, 1000)
            val absent = (
                remainingRecords.count { it.statusEnum == AttendanceStatus.ABSENT } +
                    remainingBlocks.sumOf { it.absentDays }
                ).coerceIn(0, 1000)
            val medical = remainingRecords.count { it.statusEnum == AttendanceStatus.MEDICAL }
            val schoolEvent = remainingRecords.count { it.statusEnum == AttendanceStatus.SCHOOL_EVENT }
            val lastDate = remainingRecords.maxOfOrNull { it.dateKey } ?: ""

            batch.update(
                userDocRef,
                mapOf(
                    "priorPresentCount" to cleanPresent,
                    "priorAbsentCount" to cleanAbsent,
                    "baselineStartDate" to startDateKey,
                    "baselineEndDate" to endDateKey,
                    "baselinePercent" to cleanPct,
                    "presentCount" to present,
                    "absentCount" to absent,
                    "medicalCount" to medical,
                    "schoolEventCount" to schoolEvent,
                    "lastCheckInDate" to lastDate,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().awaitOfflineAware()
            scheduleSyncIfOffline()
            Result.success(overlappingRecords.size + overlappingBlocks.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun clearAttendancePercentageBaseline(
        userId: String,
        resetPriorCounts: Boolean = true
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            requireUserId()
            val updates = buildMap<String, Any> {
                put("baselineStartDate", FieldValue.delete())
                put("baselineEndDate", FieldValue.delete())
                put("baselinePercent", FieldValue.delete())
                if (resetPriorCounts) {
                    put("priorPresentCount", 0)
                    put("priorAbsentCount", 0)
                }
                put("updatedAt", FieldValue.serverTimestamp())
            }
            db.collection("users").document(userId).update(updates).awaitOfflineAware()
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateUserPreferences(
        userId: String,
        reminderEnabled: Boolean,
        reminderHour: Int,
        reminderMinute: Int,
        countExcusedAsPresent: Boolean
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            requireUserId()
            db.collection("users").document(userId).update(
                mapOf(
                    "reminderEnabled" to reminderEnabled,
                    "reminderHour" to reminderHour.coerceIn(0, 23),
                    "reminderMinute" to reminderMinute.coerceIn(0, 59),
                    "countExcusedAsPresent" to countExcusedAsPresent,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).awaitOfflineAware()
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateUserAvatar(
        userId: String,
        customAvatarBase64: String?,
        googlePhotoUrl: String? = null
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            requireUserId()
            val cleanBase64 = customAvatarBase64?.trim().orEmpty()
            require(cleanBase64.length <= 120_000) { "Selected image is too large. Please try another photo." }
            val updates = buildMap<String, Any> {
                put("customAvatarBase64", cleanBase64)
                val cleanGoogleUrl = googlePhotoUrl?.trim()?.take(500)?.ifEmpty { null }
                if (cleanGoogleUrl != null) {
                    put("photoUrl", cleanGoogleUrl)
                }
                put("updatedAt", FieldValue.serverTimestamp())
            }
            db.collection("users").document(userId).update(updates).awaitOfflineAware()
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun isPublishedNonSchoolDay(dateKey: String): Boolean {
        if (DateUtils.isWeekend(dateKey)) return true
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            return !AttendanceCalculator.isSchoolDay(dateKey, SriLankaCalendarDefaults.defaultEvents)
        }
        val profile = runCatching {
            withTimeoutOrNull(2_000L) {
                db.collection("users").document(uid).get().await().toObject(UserProfile::class.java)
            }
        }.getOrNull()
        val fetched = runCatching {
            withTimeoutOrNull(3_000L) {
                db.collection("calendar_events")
                    .whereEqualTo("published", true)
                    .get()
                    .await()
                    .toObjects(CalendarEvent::class.java)
            }
        }.getOrNull()
        val rawEvents = SriLankaCalendarDefaults.mergeEventsWithDefaults(fetched.orEmpty())
        val applicableEvents = AttendanceCalculator.filterCalendarEventsForStudent(rawEvents, profile, uid)
        if (!AttendanceCalculator.isSchoolDay(dateKey, applicableEvents)) {
            return true
        }
        if (dateKey == DateUtils.todayKey()) {
            val snap = com.example.system.AttendanceWidgetStore.load(appContext)
            if (!snap.todayNoSchoolTitle.isNullOrBlank()) {
                return true
            }
        }
        return false
    }

    suspend fun hasLoggedAttendance(userId: String, dateKey: String): Boolean {
        if (userId.isBlank()) return false
        return runCatching {
            withTimeoutOrNull(2_500L) {
                db.collection("users").document(userId)
                    .collection("attendance").document(dateKey)
                    .get().await().exists()
            } ?: false
        }.getOrDefault(false)
    }

    suspend fun getQuickWidgetMetrics(userId: String, todayKey: String): Triple<UserProfile?, List<AttendanceRecord>, List<CalendarEvent>> {
        val profile = runCatching {
            withTimeoutOrNull(2_500L) {
                db.collection("users").document(userId).get().await().toObject(UserProfile::class.java)
            }
        }.getOrNull()
        val records = runCatching {
            withTimeoutOrNull(2_500L) {
                db.collection("users").document(userId).collection("attendance")
                    .get().await().toObjects(AttendanceRecord::class.java)
            }
        }.getOrNull().orEmpty()
        val fetchedEvents = runCatching {
            withTimeoutOrNull(2_500L) {
                db.collection("calendar_events").whereEqualTo("published", true)
                    .get().await().toObjects(CalendarEvent::class.java)
            }
        }.getOrNull().orEmpty()
        val events = SriLankaCalendarDefaults.mergeEventsWithDefaults(fetchedEvents)
        return Triple(profile, records, AttendanceCalculator.filterCalendarEventsForStudent(events, profile, userId))
    }

    suspend fun getQuickWidgetPeriodBlocks(userId: String): List<AttendancePeriodBlock> {
        return runCatching {
            withTimeoutOrNull(2_000L) {
                db.collection("users").document(userId).collection("attendance_periods")
                    .get().await().toObjects(AttendancePeriodBlock::class.java)
            }
        }.getOrNull().orEmpty()
    }

    suspend fun getQuickWidgetSettingsAndTerms(): Pair<AppSettings, List<AcademicTerm>> {
        val settings = runCatching {
            withTimeoutOrNull(2_000L) {
                db.collection("app_settings").document("global")
                    .get().await().toObject(AppSettings::class.java)
            }
        }.getOrNull() ?: AppSettings()
        val terms = runCatching {
            withTimeoutOrNull(2_000L) {
                db.collection("academic_terms").whereEqualTo("published", true)
                    .get().await().toObjects(AcademicTerm::class.java)
            }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: SriLankaCalendarDefaults.defaultTerms
        return settings to terms
    }

    suspend fun savePeriodBlock(
        userId: String,
        startDateKey: String,
        endDateKey: String,
        totalSchoolDays: Int,
        presentDays: Int,
        absentDays: Int,
        percentage: Double,
        entryMode: AttendancePeriodEntryMode,
        label: String?,
        existingRecords: List<AttendanceRecord>,
        existingBlockId: String? = null,
        existingPeriodBlocks: List<AttendancePeriodBlock> = emptyList(),
        lockedBaselineRange: Pair<String, String>? = null
    ): Result<Int> {
        val path = "users/$userId/attendance_periods"
        return try {
            requireUserId()
            val dateRegex = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
            require(startDateKey.matches(dateRegex) && endDateKey.matches(dateRegex)) {
                "Choose valid start and end dates (YYYY-MM-DD)"
            }
            require(startDateKey <= endDateKey) { "End date must be on or after start date" }
            require(endDateKey <= DateUtils.todayKey()) { "End date cannot be in the future" }
            if (lockedBaselineRange != null) {
                require(startDateKey > lockedBaselineRange.second) {
                    "This period overlaps your imported baseline (up to ${DateUtils.formatReadableShort(lockedBaselineRange.second)}). Pick dates after it to avoid double-counting."
                }
            }
            val targetDocId = existingBlockId?.takeIf { it.isNotBlank() }
                ?: "period_${startDateKey.replace("-", "")}_${endDateKey.replace("-", "")}"
            val conflictingBlock = existingPeriodBlocks.firstOrNull { block ->
                block.id != targetDocId && block.overlapsRange(startDateKey, endDateKey)
            }
            require(conflictingBlock == null) {
                val rangeText = conflictingBlock?.let {
                    "${DateUtils.formatReadableShort(it.startDate)} – ${DateUtils.formatReadableShort(it.endDate)}"
                }.orEmpty()
                "Overlaps existing locked period ($rangeText). Unlock it first or pick non-overlapping dates."
            }

            val cleanTotal = totalSchoolDays.coerceIn(1, 600)
            val cleanPresent = presentDays.coerceIn(0, cleanTotal)
            val cleanAbsent = (cleanTotal - cleanPresent).coerceIn(0, cleanTotal)
            val cleanPct = percentage.coerceIn(0.0, 100.0)
            val cleanLabel = label?.trim()?.take(80)?.ifEmpty { null }

            val periodsCol = db.collection("users").document(userId).collection("attendance_periods")
            val docRef = periodsCol.document(targetDocId)
            val alreadyExists = if (!existingBlockId.isNullOrBlank()) {
                true
            } else {
                runCatching { withTimeoutOrNull(2_000L) { docRef.get().await().exists() } ?: false }.getOrDefault(false)
            }

            val uniqueRecords = AttendanceCalculator.deduplicateRecords(existingRecords)
            val overlapping = uniqueRecords.filter { it.dateKey >= startDateKey && it.dateKey <= endDateKey }
            val batch = db.batch()
            if (alreadyExists) {
                val updates = mutableMapOf<String, Any>(
                    "startDate" to startDateKey,
                    "endDate" to endDateKey,
                    "totalSchoolDays" to cleanTotal,
                    "presentDays" to cleanPresent,
                    "absentDays" to cleanAbsent,
                    "percentage" to cleanPct,
                    "entryMode" to entryMode.raw,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (cleanLabel != null) {
                    updates["label"] = cleanLabel
                } else {
                    updates["label"] = FieldValue.delete()
                }
                batch.update(docRef, updates)
            } else {
                val payload = mapOf(
                    "userId" to userId,
                    "startDate" to startDateKey,
                    "endDate" to endDateKey,
                    "totalSchoolDays" to cleanTotal,
                    "presentDays" to cleanPresent,
                    "absentDays" to cleanAbsent,
                    "percentage" to cleanPct,
                    "entryMode" to entryMode.raw,
                    "label" to cleanLabel,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                batch.set(docRef, payload)
            }

            val userDocRef = db.collection("users").document(userId)
            val attendanceCol = userDocRef.collection("attendance")
            overlapping.forEach { rec ->
                if (rec.dateKey.length == 10) {
                    batch.delete(attendanceCol.document(rec.dateKey))
                }
            }
            val otherActiveBlocks = AttendanceCalculator.deduplicatePeriodBlocks(
                existingPeriodBlocks.filter { it.id.isNotBlank() && it.id != targetDocId },
                lockedBaselineRange
            )
            val remaining = uniqueRecords.filterNot { rec ->
                (rec.dateKey >= startDateKey && rec.dateKey <= endDateKey) ||
                    DateUtils.isWeekend(rec.dateKey) ||
                    (lockedBaselineRange != null && rec.dateKey <= lockedBaselineRange.second) ||
                    otherActiveBlocks.any { it.containsDate(rec.dateKey) }
            }
            val blocksPresentTotal = cleanPresent + otherActiveBlocks.sumOf { it.presentDays }
            val blocksAbsentTotal = cleanAbsent + otherActiveBlocks.sumOf { it.absentDays }
            val present = (remaining.count { it.statusEnum == AttendanceStatus.PRESENT } + blocksPresentTotal).coerceIn(0, 1000)
            val absent = (remaining.count { it.statusEnum == AttendanceStatus.ABSENT } + blocksAbsentTotal).coerceIn(0, 1000)
            val medical = remaining.count { it.statusEnum == AttendanceStatus.MEDICAL }.coerceIn(0, 1000)
            val schoolEvent = remaining.count { it.statusEnum == AttendanceStatus.SCHOOL_EVENT }.coerceIn(0, 1000)
            val lastDate = remaining.maxOfOrNull { it.dateKey } ?: ""
            batch.update(
                userDocRef,
                mapOf(
                    "presentCount" to present,
                    "absentCount" to absent,
                    "medicalCount" to medical,
                    "schoolEventCount" to schoolEvent,
                    "lastCheckInDate" to lastDate,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().awaitOfflineAware()
            scheduleSyncIfOffline()
            Result.success(overlapping.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deletePeriodBlock(userId: String, periodId: String): Result<Unit> {
        val path = "users/$userId/attendance_periods/$periodId"
        return try {
            requireUserId()
            db.collection("users").document(userId)
                .collection("attendance_periods").document(periodId)
                .delete().awaitOfflineAware()
            runCatching {
                val records = db.collection("users").document(userId).collection("attendance")
                    .get().await().toObjects(AttendanceRecord::class.java)
                updateProfileCounterFields(userId, records)
            }
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun savePersonalMarker(
        userId: String,
        dateKey: String,
        title: String,
        category: PersonalMarkerCategory,
        note: String?,
        existingMarkerId: String? = null,
        mandatorySbaLab: Boolean = false
    ): Result<Unit> {
        val path = "users/$userId/personal_markers"
        return try {
            requireUserId()
            val dateRegex = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
            require(dateKey.matches(dateRegex)) { "Invalid date" }
            val cleanTitle = title.trim().take(100)
            require(cleanTitle.isNotEmpty()) { "Title is required" }
            val cleanNote = note?.trim()?.take(300)?.ifEmpty { null }
            val col = db.collection("users").document(userId).collection("personal_markers")
            if (!existingMarkerId.isNullOrBlank()) {
                val updates = mutableMapOf<String, Any>(
                    "dateKey" to dateKey,
                    "title" to cleanTitle,
                    "category" to category.raw,
                    "mandatorySbaLab" to mandatorySbaLab,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (cleanNote != null) {
                    updates["note"] = cleanNote
                } else {
                    updates["note"] = FieldValue.delete()
                }
                col.document(existingMarkerId).update(updates).awaitOfflineAware()
            } else {
                val payload = mapOf(
                    "userId" to userId,
                    "dateKey" to dateKey,
                    "title" to cleanTitle,
                    "category" to category.raw,
                    "note" to cleanNote,
                    "mandatorySbaLab" to mandatorySbaLab,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                col.document().set(payload).awaitOfflineAware()
            }
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deletePersonalMarker(userId: String, markerId: String): Result<Unit> {
        val path = "users/$userId/personal_markers/$markerId"
        return try {
            requireUserId()
            db.collection("users").document(userId)
                .collection("personal_markers").document(markerId)
                .delete().awaitOfflineAware()
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun bulkUpsertAttendance(
        targetUserId: String,
        dateKeys: List<String>,
        status: AttendanceStatus,
        note: String?,
        terms: List<AcademicTerm>,
        existingRecords: List<AttendanceRecord>,
        lockedBaselineRange: Pair<String, String>? = null,
        periodBlocks: List<AttendancePeriodBlock> = emptyList()
    ): Result<Int> {
        val path = "users/$targetUserId/attendance"
        return try {
            requireUserId()
            val cleanBlocks = AttendanceCalculator.deduplicatePeriodBlocks(periodBlocks, lockedBaselineRange)
            val cleanDates = dateKeys
                .filter { dk ->
                    dk.matches(Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")) &&
                        !DateUtils.isWeekend(dk) &&
                        (lockedBaselineRange == null || dk > lockedBaselineRange.second) &&
                        cleanBlocks.none { it.containsDate(dk) }
                }
                .distinct()
            if (cleanDates.isEmpty()) return Result.success(0)

            val cleanNote = note?.trim()?.take(300)?.ifEmpty { null }
            val existingByDate = AttendanceCalculator.deduplicateRecords(existingRecords).associateBy { it.dateKey }
            val userDocRef = db.collection("users").document(targetUserId)
            val attendanceCol = userDocRef.collection("attendance")
            val batch = db.batch()

            val merged = existingByDate.toMutableMap()
            cleanDates.forEach { dateKey ->
                val termId = AttendanceCalculator.resolveTermIdForDate(dateKey, terms)
                val docRef = attendanceCol.document(dateKey)
                val existing = existingByDate[dateKey]
                if (existing != null) {
                    val updates = mutableMapOf<String, Any>(
                        "termId" to termId,
                        "status" to status.raw,
                        "subjectTags" to existing.subjectTags.take(6),
                        "markedBy" to "student",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (cleanNote != null) {
                        updates["note"] = cleanNote
                    }
                    batch.update(docRef, updates)
                    merged[dateKey] = existing.copy(termId = termId, status = status.raw, note = cleanNote ?: existing.note)
                } else {
                    val payload = mapOf(
                        "userId" to targetUserId,
                        "dateKey" to dateKey,
                        "termId" to termId,
                        "status" to status.raw,
                        "subjectTags" to emptyList<String>(),
                        "note" to cleanNote,
                        "markedBy" to "student",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    ).filterValues { it != null }
                    batch.set(docRef, payload)
                    merged[dateKey] = AttendanceRecord(
                        id = dateKey,
                        userId = targetUserId,
                        dateKey = dateKey,
                        termId = termId,
                        status = status.raw,
                        note = cleanNote
                    )
                }
            }

            val allRecs = merged.values.filter { rec ->
                !DateUtils.isWeekend(rec.dateKey) &&
                    (lockedBaselineRange == null || rec.dateKey > lockedBaselineRange.second) &&
                    cleanBlocks.none { it.containsDate(rec.dateKey) }
            }
            val blocksPresentTotal = cleanBlocks.sumOf { it.presentDays }
            val blocksAbsentTotal = cleanBlocks.sumOf { it.absentDays }
            batch.update(
                userDocRef,
                mapOf(
                    "presentCount" to (allRecs.count { it.statusEnum == AttendanceStatus.PRESENT } + blocksPresentTotal).coerceIn(0, 1000),
                    "absentCount" to (allRecs.count { it.statusEnum == AttendanceStatus.ABSENT } + blocksAbsentTotal).coerceIn(0, 1000),
                    "medicalCount" to allRecs.count { it.statusEnum == AttendanceStatus.MEDICAL }.coerceIn(0, 1000),
                    "schoolEventCount" to allRecs.count { it.statusEnum == AttendanceStatus.SCHOOL_EVENT }.coerceIn(0, 1000),
                    "lastCheckInDate" to (allRecs.maxOfOrNull { it.dateKey } ?: ""),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().awaitOfflineAware()
            scheduleSyncIfOffline()
            Result.success(cleanDates.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertStudentTrendSummary(summary: StudentTrendSummary): Result<Unit> {
        val uid = summary.userId.ifBlank { auth.currentUser?.uid.orEmpty() }
        if (uid.isBlank() || auth.currentUser?.uid != uid) return Result.success(Unit)
        val path = "student_trend_summaries/$uid"
        return try {
            val cleanTotalsJson = summary.monthlyTotalsJson.ifBlank { "{}" }.take(8000)
            val cleanWeekdayJson = summary.monthlyWeekdayJson.ifBlank { "{}" }.take(16000)
            val cleanAtt = List(5) { idx -> summary.allTimeWeekdayAttended.getOrElse(idx) { 0 }.coerceIn(0, 1000) }
            val cleanAbs = List(5) { idx -> summary.allTimeWeekdayAbsent.getOrElse(idx) { 0 }.coerceIn(0, 1000) }
            val payload = mutableMapOf<String, Any>(
                "userId" to uid,
                "monthlyTotalsJson" to cleanTotalsJson,
                "monthlyWeekdayJson" to cleanWeekdayJson,
                "allTimeWeekdayAttended" to cleanAtt,
                "allTimeWeekdayAbsent" to cleanAbs,
                "totalAttended" to summary.totalAttended.coerceIn(0, 3000),
                "totalAbsent" to summary.totalAbsent.coerceIn(0, 3000),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            summary.grade?.trim()?.take(32)?.takeIf { it.isNotEmpty() }?.let { payload["grade"] = it }
            summary.alStream?.trim()?.take(48)?.takeIf { it.isNotEmpty() }?.let { payload["alStream"] = it }
            summary.className?.trim()?.take(32)?.takeIf { it.isNotEmpty() }?.let { payload["className"] = it }
            db.collection("student_trend_summaries").document(uid)
                .set(payload)
                .awaitOfflineAware()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("AttendanceRepo", "Trend summary sync skipped: ${e.message}")
            Result.failure(e)
        }
    }

    // --- NEXT-DAY SCHOOL POLL VOTES ---

    fun observeNextDayVotesForDate(targetDateKey: String): Flow<List<NextDaySchoolVote>> = flow {
        val uid = requireUserId()
        if (!targetDateKey.matches(Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$"))) {
            emit(emptyList())
            return@flow
        }
        val path = "next_day_votes"
        emitAll(
            db.collection("next_day_votes")
                .whereEqualTo("targetDateKey", targetDateKey)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        NextDaySchoolVote::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    suspend fun getNextDayVotesForDate(targetDateKey: String): List<NextDaySchoolVote> {
        if (!targetDateKey.matches(Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$"))) return emptyList()
        return runCatching {
            withTimeoutOrNull(3_000L) {
                db.collection("next_day_votes")
                    .whereEqualTo("targetDateKey", targetDateKey)
                    .get()
                    .await()
                    .toObjects(NextDaySchoolVote::class.java)
            }
        }.getOrNull().orEmpty()
    }

    suspend fun getMyNextDayVote(userId: String, targetDateKey: String): NextDaySchoolVote? {
        if (userId.isBlank() || !targetDateKey.matches(Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$"))) return null
        return runCatching {
            withTimeoutOrNull(2_500L) {
                val doc = db.collection("next_day_votes")
                    .document("${targetDateKey}_$userId")
                    .get()
                    .await()
                if (doc.exists()) doc.toObject(NextDaySchoolVote::class.java) else null
            }
        }.getOrNull()
    }

    suspend fun submitNextDayVote(
        userId: String,
        targetDateKey: String,
        going: Boolean,
        profile: UserProfile?,
        reasonTag: String? = null
    ): Result<Unit> {
        val docId = "${targetDateKey}_$userId"
        val path = "next_day_votes/$docId"
        return try {
            requireUserId()
            require(targetDateKey.matches(Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$"))) {
                "Invalid poll date"
            }
            val docRef = db.collection("next_day_votes").document(docId)
            val alreadyExists = runCatching {
                withTimeoutOrNull(2_000L) { docRef.get().await().exists() } ?: false
            }.getOrDefault(false)

            val cleanGrade = profile?.grade?.trim()?.take(32)?.ifEmpty { null }
            val cleanStream = profile?.alStream?.trim()?.take(48)?.ifEmpty { null }
            val cleanClass = profile?.className?.trim()?.take(32)?.ifEmpty { null }
            val cleanReason = NextDayVoteReason.fromRaw(reasonTag)?.raw

            if (alreadyExists) {
                val updates = mutableMapOf<String, Any>(
                    "going" to going,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (cleanGrade != null) updates["grade"] = cleanGrade
                if (cleanStream != null) updates["alStream"] = cleanStream
                if (cleanClass != null) updates["className"] = cleanClass
                updates["reasonTag"] = cleanReason ?: ""
                docRef.update(updates).awaitOfflineAware()
            } else {
                val payload = mapOf(
                    "userId" to userId,
                    "targetDateKey" to targetDateKey,
                    "going" to going,
                    "grade" to cleanGrade,
                    "alStream" to cleanStream,
                    "className" to cleanClass,
                    "reasonTag" to cleanReason,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).awaitOfflineAware()
            }
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // --- CLASS STREAK ARENA & FRIENDLY CHEERS (ZERO PII) ---

    fun observeClassStreakEntries(): Flow<List<ClassStreakEntry>> = flow {
        val uid = requireUserId()
        val path = "class_streak_entries"
        emitAll(
            db.collection("class_streak_entries")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ClassStreakEntry::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    suspend fun upsertOwnClassStreakEntry(
        userId: String,
        displayAlias: String,
        grade: String,
        alStream: String,
        className: String,
        currentStreak: Int,
        bestStreak: Int,
        weeklyAttended: Int,
        weeklyTotal: Int,
        weekKey: String,
        optedIn: Boolean
    ): Result<Unit> {
        if (userId.isBlank() || auth.currentUser?.uid != userId) return Result.success(Unit)
        val cleanClass = className.trim().take(20)
        if (cleanClass.isEmpty()) return Result.success(Unit)
        val path = "class_streak_entries/$userId"
        return try {
            val cleanAlias = displayAlias.trim().ifEmpty { "Anonymous Student" }.take(24)
            val safeGrade = if (grade in AppConstants.GRADES) grade else "Grade 13"
            val safeStream = if (alStream in AppConstants.AL_STREAMS) alStream else "Physical Science"
            val safeCurrent = currentStreak.coerceIn(0, 400)
            val safeBest = maxOf(bestStreak, safeCurrent).coerceIn(safeCurrent, 400)
            val safeWeekTotal = weeklyTotal.coerceIn(0, 7)
            val safeWeekAtt = weeklyAttended.coerceIn(0, safeWeekTotal)
            val safeWeekKey = weekKey.trim().ifEmpty { DateUtils.isoWeekKey() }.take(12)

            val docRef = db.collection("class_streak_entries").document(userId)
            val existing = runCatching {
                withTimeoutOrNull(2_000L) { docRef.get().await() }
            }.getOrNull()

            if (existing != null && existing.exists()) {
                val updates = mapOf(
                    "displayAlias" to cleanAlias,
                    "grade" to safeGrade,
                    "alStream" to safeStream,
                    "className" to cleanClass,
                    "currentStreak" to safeCurrent,
                    "bestStreak" to safeBest,
                    "weeklyAttended" to safeWeekAtt,
                    "weeklyTotal" to safeWeekTotal,
                    "weekKey" to safeWeekKey,
                    "optedIn" to optedIn,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updates).awaitOfflineAware()
            } else {
                val payload = mapOf(
                    "userId" to userId,
                    "displayAlias" to cleanAlias,
                    "grade" to safeGrade,
                    "alStream" to safeStream,
                    "className" to cleanClass,
                    "currentStreak" to safeCurrent,
                    "bestStreak" to safeBest,
                    "weeklyAttended" to safeWeekAtt,
                    "weeklyTotal" to safeWeekTotal,
                    "weekKey" to safeWeekKey,
                    "cheerCount" to 0,
                    "optedIn" to optedIn,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).awaitOfflineAware()
            }
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("AttendanceRepo", "Class streak sync skipped: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun cheerClassmate(targetUserId: String): Result<Unit> {
        val currentUid = auth.currentUser?.uid.orEmpty()
        if (currentUid.isBlank() || targetUserId.isBlank() || currentUid == targetUserId) {
            return Result.failure(IllegalArgumentException("Cannot cheer own entry"))
        }
        val path = "class_streak_entries/$targetUserId"
        return try {
            db.collection("class_streak_entries").document(targetUserId)
                .update(
                    mapOf(
                        "cheerCount" to FieldValue.increment(1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .awaitOfflineAware()
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- ATTENDANCE MUTATIONS ---

    suspend fun upsertAttendance(
        targetUserId: String,
        dateKey: String,
        termId: String,
        status: AttendanceStatus,
        subjectTags: List<String>,
        note: String?,
        markedBy: String,
        existingRecords: List<AttendanceRecord>? = null
    ): Result<Unit> {
        val path = "users/$targetUserId/attendance/$dateKey"
        return try {
            requireUserId()
            require(dateKey.matches(Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$"))) { "Invalid date key" }
            val cleanTermId = termId.trim().ifEmpty { "term_3_2026" }.take(60)
            val cleanSubjects = subjectTags.map { it.trim().take(60) }.filter { it.isNotEmpty() }.take(6)
            val cleanNote = note?.trim()?.take(200)?.ifEmpty { null }
            val cleanMarkedBy = if (markedBy == "admin") "admin" else "student"

            val docRef = db.collection("users").document(targetUserId)
                .collection("attendance").document(dateKey)

            val alreadyExists = existingRecords?.any { it.dateKey == dateKey }
                ?: runCatching { docRef.get().await().exists() }.getOrDefault(false)

            if (alreadyExists) {
                val updates = mutableMapOf<String, Any>(
                    "termId" to cleanTermId,
                    "status" to status.raw,
                    "subjectTags" to cleanSubjects,
                    "markedBy" to cleanMarkedBy,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                updates["note"] = cleanNote ?: ""
                docRef.update(updates).awaitOfflineAware()
            } else {
                val payload = mapOf(
                    "userId" to targetUserId,
                    "dateKey" to dateKey,
                    "termId" to cleanTermId,
                    "status" to status.raw,
                    "subjectTags" to cleanSubjects,
                    "note" to cleanNote,
                    "markedBy" to cleanMarkedBy,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).awaitOfflineAware()
            }

            syncProfileCounters(targetUserId, dateKey, status, existingRecords)
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteAttendance(
        targetUserId: String,
        dateKey: String,
        existingRecords: List<AttendanceRecord>? = null
    ): Result<Unit> {
        val path = "users/$targetUserId/attendance/$dateKey"
        return try {
            requireUserId()
            db.collection("users").document(targetUserId)
                .collection("attendance").document(dateKey)
                .delete()
                .awaitOfflineAware()

            val remaining = existingRecords?.filterNot { it.dateKey == dateKey }
                ?: runCatching {
                    withTimeoutOrNull(2_500L) {
                        db.collection("users").document(targetUserId).collection("attendance")
                            .get().await().toObjects(AttendanceRecord::class.java)
                            .filterNot { it.dateKey == dateKey }
                    }
                }.getOrNull()
            if (remaining != null) {
                updateProfileCounterFields(targetUserId, remaining)
            }
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private suspend fun syncProfileCounters(
        targetUserId: String,
        dateKey: String,
        status: AttendanceStatus,
        existingRecords: List<AttendanceRecord>?
    ) {
        val updatedList = if (existingRecords != null) {
            existingRecords.filterNot { it.dateKey == dateKey } +
                AttendanceRecord(userId = targetUserId, dateKey = dateKey, status = status.raw)
        } else {
            runCatching {
                db.collection("users").document(targetUserId).collection("attendance")
                    .get().await().toObjects(AttendanceRecord::class.java)
            }.getOrNull() ?: return
        }
        updateProfileCounterFields(targetUserId, updatedList)
    }

    private suspend fun updateProfileCounterFields(
        targetUserId: String,
        records: List<AttendanceRecord>
    ) {
        val userDocRef = db.collection("users").document(targetUserId)
        val profile = runCatching {
            withTimeoutOrNull(2_000L) { userDocRef.get().await().toObject(UserProfile::class.java) }
        }.getOrNull()
        val lockedBaselineRange = profile?.lockedBaselineRange
        val periodBlocks = runCatching {
            withTimeoutOrNull(2_000L) {
                userDocRef.collection("attendance_periods").get().await().toObjects(AttendancePeriodBlock::class.java)
            }
        }.getOrNull().orEmpty()
        val settings = runCatching {
            withTimeoutOrNull(1_500L) {
                db.collection("app_settings").document("global").get().await().toObject(AppSettings::class.java)
            }
        }.getOrNull() ?: AppSettings()
        val schoolStartKey = settings.effectiveSchoolStartDate(profile?.alExamYear)
        val fetchedEvents = runCatching {
            withTimeoutOrNull(1_500L) {
                db.collection("calendar_events").whereEqualTo("published", true)
                    .get().await().toObjects(CalendarEvent::class.java)
            }
        }.getOrNull().orEmpty()
        val rawEvents = SriLankaCalendarDefaults.mergeEventsWithDefaults(fetchedEvents)
        val effectiveEvents = AttendanceCalculator.filterCalendarEventsForStudent(rawEvents, profile, targetUserId)
        val nonSchoolDates = effectiveEvents.filter { it.nonSchoolDay }.map { it.dateKey }.toSet()

        val cleanBlocks = AttendanceCalculator.deduplicatePeriodBlocks(periodBlocks, lockedBaselineRange)
        val uniqueRecords = AttendanceCalculator.deduplicateRecords(records)
            .filterNot { rec ->
                DateUtils.isWeekend(rec.dateKey) ||
                    rec.dateKey in nonSchoolDates ||
                    rec.dateKey < schoolStartKey ||
                    (lockedBaselineRange != null && rec.dateKey <= lockedBaselineRange.second) ||
                    cleanBlocks.any { it.containsDate(rec.dateKey) }
            }
        val blocksPresent = cleanBlocks.sumOf { it.presentDays }
        val blocksAbsent = cleanBlocks.sumOf { it.absentDays }
        val present = (uniqueRecords.count { it.statusEnum == AttendanceStatus.PRESENT } + blocksPresent).coerceIn(0, 1000)
        val absent = (uniqueRecords.count { it.statusEnum == AttendanceStatus.ABSENT } + blocksAbsent).coerceIn(0, 1000)
        val medical = uniqueRecords.count { it.statusEnum == AttendanceStatus.MEDICAL }.coerceIn(0, 1000)
        val schoolEvent = uniqueRecords.count { it.statusEnum == AttendanceStatus.SCHOOL_EVENT }.coerceIn(0, 1000)
        val lastDate = uniqueRecords.maxOfOrNull { it.dateKey } ?: ""
        runCatching {
            userDocRef.update(
                mapOf(
                    "presentCount" to present,
                    "absentCount" to absent,
                    "medicalCount" to medical,
                    "schoolEventCount" to schoolEvent,
                    "lastCheckInDate" to lastDate,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).awaitOfflineAware()
        }
        // Keep student_trend_summaries synced when non-guest profile counters or periods change (including admin edits)
        if (profile != null && !profile.guestObserver && profile.setupCompleted) {
            val summary = AttendanceCalculator.buildStudentTrendSummary(
                userId = targetUserId,
                records = records,
                periodBlocks = periodBlocks,
                priorPresent = profile.priorPresentCount,
                priorAbsent = profile.priorAbsentCount,
                grade = profile.grade,
                alStream = profile.alStream,
                className = profile.className,
                lockedRange = lockedBaselineRange,
                calendarEvents = effectiveEvents,
                schoolStartDate = schoolStartKey
            )
            if (summary.totalCounted > 0) {
                runCatching { upsertStudentTrendSummaryForUser(targetUserId, summary) }
            }
        }
    }

    private suspend fun upsertStudentTrendSummaryForUser(targetUserId: String, summary: StudentTrendSummary) {
        if (targetUserId.isBlank()) return
        val cleanTotalsJson = summary.monthlyTotalsJson.ifBlank { "{}" }.take(8000)
        val cleanWeekdayJson = summary.monthlyWeekdayJson.ifBlank { "{}" }.take(16000)
        val cleanAtt = List(5) { idx -> summary.allTimeWeekdayAttended.getOrElse(idx) { 0 }.coerceIn(0, 1000) }
        val cleanAbs = List(5) { idx -> summary.allTimeWeekdayAbsent.getOrElse(idx) { 0 }.coerceIn(0, 1000) }
        val payload = mutableMapOf<String, Any>(
            "userId" to targetUserId,
            "monthlyTotalsJson" to cleanTotalsJson,
            "monthlyWeekdayJson" to cleanWeekdayJson,
            "allTimeWeekdayAttended" to cleanAtt,
            "allTimeWeekdayAbsent" to cleanAbs,
            "totalAttended" to summary.totalAttended.coerceIn(0, 3000),
            "totalAbsent" to summary.totalAbsent.coerceIn(0, 3000),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        summary.grade?.trim()?.take(32)?.takeIf { it.isNotEmpty() }?.let { payload["grade"] = it }
        summary.alStream?.trim()?.take(48)?.takeIf { it.isNotEmpty() }?.let { payload["alStream"] = it }
        summary.className?.trim()?.take(32)?.takeIf { it.isNotEmpty() }?.let { payload["className"] = it }
        db.collection("student_trend_summaries").document(targetUserId)
            .set(payload)
            .awaitOfflineAware()
    }

    suspend fun reconcileUserCountersWithPeriodBlocks(
        userId: String,
        records: List<AttendanceRecord>,
        periodBlocks: List<AttendancePeriodBlock>,
        lockedBaselineRange: Pair<String, String>?,
        calendarEvents: List<CalendarEvent> = emptyList(),
        schoolStartDate: String? = null
    ) {
        if (userId.isBlank() || auth.currentUser?.uid != userId) return
        val nonSchoolDates = calendarEvents.filter { it.nonSchoolDay }.map { it.dateKey }.toSet()
        val validSchoolStart = schoolStartDate?.trim()?.takeIf { it.length == 10 }
        val cleanBlocks = AttendanceCalculator.deduplicatePeriodBlocks(periodBlocks, lockedBaselineRange)
        val uniqueRecords = AttendanceCalculator.deduplicateRecords(records)
            .filterNot { rec ->
                DateUtils.isWeekend(rec.dateKey) ||
                    rec.dateKey in nonSchoolDates ||
                    (validSchoolStart != null && rec.dateKey < validSchoolStart) ||
                    (lockedBaselineRange != null && rec.dateKey <= lockedBaselineRange.second) ||
                    cleanBlocks.any { it.containsDate(rec.dateKey) }
            }
        val present = (uniqueRecords.count { it.statusEnum == AttendanceStatus.PRESENT } + cleanBlocks.sumOf { it.presentDays }).coerceIn(0, 1000)
        val absent = (uniqueRecords.count { it.statusEnum == AttendanceStatus.ABSENT } + cleanBlocks.sumOf { it.absentDays }).coerceIn(0, 1000)
        val medical = uniqueRecords.count { it.statusEnum == AttendanceStatus.MEDICAL }.coerceIn(0, 1000)
        val schoolEvent = uniqueRecords.count { it.statusEnum == AttendanceStatus.SCHOOL_EVENT }.coerceIn(0, 1000)
        runCatching {
            db.collection("users").document(userId).update(
                mapOf(
                    "presentCount" to present,
                    "absentCount" to absent,
                    "medicalCount" to medical,
                    "schoolEventCount" to schoolEvent,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).awaitOfflineAware()
        }
    }

    // --- ADMIN MUTATIONS (NOTICES, TERMS, CALENDAR EVENTS, GLOBAL SETTINGS) ---

    suspend fun saveNotice(
        noticeId: String?,
        title: String,
        message: String,
        category: NoticeCategory,
        pinned: Boolean,
        targetType: NoticeTargetType,
        targetValue: String?,
        eventDate: String?,
        urgent: Boolean,
        published: Boolean,
        scheduledAtMillis: Long? = null
    ): Result<Unit> {
        val docRef = if (noticeId.isNullOrBlank()) {
            db.collection("notices").document()
        } else {
            db.collection("notices").document(noticeId)
        }
        val path = docRef.path
        return try {
            requireUserId()
            val cleanTitle = title.trim().take(120)
            val cleanMsg = message.trim().take(1000)
            require(cleanTitle.isNotEmpty()) { "Notice title is required" }
            require(cleanMsg.isNotEmpty()) { "Notice message is required" }

            val cleanTargetVal = if (targetType == NoticeTargetType.ALL) null else targetValue?.trim()?.take(60)?.ifEmpty { null }
            val cleanEventDate = eventDate?.trim()?.takeIf { it.matches(Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")) }
            val priority = if (urgent) "urgent" else "normal"
            val cleanScheduledAt = scheduledAtMillis?.takeIf { it > 0L }

            if (noticeId.isNullOrBlank()) {
                val payload = mapOf(
                    "title" to cleanTitle,
                    "message" to cleanMsg,
                    "category" to category.raw,
                    "pinned" to pinned,
                    "targetType" to targetType.raw,
                    "targetValue" to cleanTargetVal,
                    "eventDate" to cleanEventDate,
                    "priority" to priority,
                    "published" to published,
                    "scheduledAtMillis" to cleanScheduledAt,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).awaitOfflineAware()
            } else {
                val updates = mutableMapOf<String, Any>(
                    "title" to cleanTitle,
                    "message" to cleanMsg,
                    "category" to category.raw,
                    "pinned" to pinned,
                    "targetType" to targetType.raw,
                    "targetValue" to (cleanTargetVal ?: ""),
                    "eventDate" to (cleanEventDate ?: ""),
                    "priority" to priority,
                    "published" to published,
                    "scheduledAtMillis" to (cleanScheduledAt ?: FieldValue.delete()),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updates).awaitOfflineAware()
            }
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleNoticePin(noticeId: String, pinned: Boolean): Result<Unit> {
        val path = "notices/$noticeId"
        return try {
            requireUserId()
            db.collection("notices").document(noticeId).update(
                mapOf(
                    "pinned" to pinned,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).awaitOfflineAware()
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteNotice(noticeId: String): Result<Unit> {
        val path = "notices/$noticeId"
        return try {
            requireUserId()
            db.collection("notices").document(noticeId).delete().awaitOfflineAware()
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun saveCalendarEvent(
        eventId: String?,
        title: String,
        dateKey: String,
        eventType: CalendarEventType,
        academicYear: Int,
        description: String?,
        targetType: CalendarEventTargetType = CalendarEventTargetType.ALL,
        targetValue: String? = null,
        targetAll: Boolean? = null,
        targetGrades: List<String> = emptyList(),
        targetStreams: List<String> = emptyList(),
        targetClasses: List<String> = emptyList(),
        targetUserIds: List<String> = emptyList(),
        audienceSummary: String? = null,
        alsoSendNotification: Boolean = false
    ): Result<Unit> {
        val docRef = if (eventId.isNullOrBlank()) {
            db.collection("calendar_events").document()
        } else {
            db.collection("calendar_events").document(eventId)
        }
        val path = docRef.path
        return try {
            requireUserId()
            val cleanTitle = title.trim().take(100)
            require(cleanTitle.isNotEmpty()) { "Title is required" }
            require(dateKey.matches(Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$"))) { "Date must be YYYY-MM-DD" }
            val cleanDesc = description?.trim()?.take(500)?.ifEmpty { null }
            val cleanTargetVal = if (targetType == CalendarEventTargetType.ALL) {
                null
            } else {
                targetValue?.trim()?.take(60)?.ifEmpty { null }
            }

            val useMultiAudience = targetAll != null ||
                targetGrades.isNotEmpty() ||
                targetStreams.isNotEmpty() ||
                targetClasses.isNotEmpty() ||
                targetUserIds.isNotEmpty()
            val resolvedTargetAll = targetAll ?: (targetType == CalendarEventTargetType.ALL)
            val cleanGrades = if (resolvedTargetAll) emptyList() else targetGrades.map { it.trim().take(60) }.filter { it.isNotEmpty() }.distinct().take(10)
            val cleanStreams = if (resolvedTargetAll) emptyList() else targetStreams.map { it.trim().take(60) }.filter { it.isNotEmpty() }.distinct().take(10)
            val cleanClasses = if (resolvedTargetAll) emptyList() else targetClasses.map { it.trim().take(60) }.filter { it.isNotEmpty() }.distinct().take(30)
            val cleanUsers = if (resolvedTargetAll) emptyList() else targetUserIds.map { it.trim().take(60) }.filter { it.isNotEmpty() }.distinct().take(50)
            val cleanSummary = audienceSummary?.trim()?.take(200)?.ifEmpty { null }
                ?: if (resolvedTargetAll) "All Students" else buildList {
                    if (cleanGrades.isNotEmpty()) add(cleanGrades.joinToString(", "))
                    if (cleanStreams.isNotEmpty()) add(cleanStreams.joinToString(", "))
                    if (cleanClasses.isNotEmpty()) add(cleanClasses.joinToString(", "))
                    if (cleanUsers.isNotEmpty()) add("${cleanUsers.size} student${if (cleanUsers.size == 1) "" else "s"}")
                }.joinToString(" • ").ifEmpty { cleanTargetVal ?: "Selected Group" }

            val exists = !eventId.isNullOrBlank() && runCatching { docRef.get().await().exists() }.getOrDefault(false)
            if (exists) {
                val updates = mutableMapOf<String, Any>(
                    "title" to cleanTitle,
                    "dateKey" to dateKey,
                    "eventType" to eventType.raw,
                    "academicYear" to academicYear.coerceIn(2024, 2035),
                    "description" to (cleanDesc ?: ""),
                    "targetType" to targetType.raw,
                    "targetValue" to (cleanTargetVal ?: ""),
                    "published" to true,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (useMultiAudience) {
                    updates["targetAll"] = resolvedTargetAll
                    updates["targetGrades"] = cleanGrades
                    updates["targetStreams"] = cleanStreams
                    updates["targetClasses"] = cleanClasses
                    updates["targetUserIds"] = cleanUsers
                    updates["audienceSummary"] = cleanSummary
                }
                docRef.update(updates).awaitOfflineAware()
            } else {
                val payload = buildMap<String, Any> {
                    put("title", cleanTitle)
                    put("dateKey", dateKey)
                    put("eventType", eventType.raw)
                    put("academicYear", academicYear.coerceIn(2024, 2035))
                    if (cleanDesc != null) put("description", cleanDesc)
                    put("targetType", targetType.raw)
                    if (cleanTargetVal != null) put("targetValue", cleanTargetVal)
                    if (useMultiAudience) {
                        put("targetAll", resolvedTargetAll)
                        put("targetGrades", cleanGrades)
                        put("targetStreams", cleanStreams)
                        put("targetClasses", cleanClasses)
                        put("targetUserIds", cleanUsers)
                        put("audienceSummary", cleanSummary)
                    }
                    put("published", true)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.set(payload).awaitOfflineAware()
            }

            if (alsoSendNotification) {
                val dateLabel = DateUtils.formatReadableShort(dateKey)
                val notifTitle = "${eventType.label}: $cleanTitle ($dateLabel)".take(120)
                val notifBody = buildString {
                    if (!cleanDesc.isNullOrBlank()) {
                        append(cleanDesc)
                    } else {
                        append("$cleanTitle scheduled on $dateLabel (${eventType.label}).")
                    }
                }.take(1000)
                sendBroadcastNotification(
                    title = notifTitle,
                    message = notifBody,
                    targetAll = resolvedTargetAll,
                    targetGrades = cleanGrades,
                    targetStreams = cleanStreams,
                    targetClasses = cleanClasses,
                    targetUserIds = cleanUsers,
                    audienceSummary = cleanSummary
                )
            }
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun saveBulkNoSchoolDays(
        dateKeys: List<String>,
        reason: String,
        targetType: CalendarEventTargetType,
        targetValue: String?,
        alsoPostNotice: Boolean
    ): Result<Int> {
        return try {
            requireUserId()
            val dateRegex = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
            val uniqueDates = dateKeys
                .map { it.trim() }
                .filter { it.matches(dateRegex) }
                .distinct()
                .sorted()
                .take(60)
            require(uniqueDates.isNotEmpty()) { "Select at least one valid date (YYYY-MM-DD)" }

            val cleanReason = reason.trim().ifEmpty { "No School Day" }.take(100)
            val cleanTargetVal = if (targetType == CalendarEventTargetType.ALL) {
                null
            } else {
                targetValue?.trim()?.take(60)?.ifEmpty { null }
            }
            if (targetType != CalendarEventTargetType.ALL) {
                require(!cleanTargetVal.isNullOrBlank()) { "Enter a ${targetType.label.lowercase()} to target" }
            }

            val audienceLabel = cleanTargetVal ?: "all students"
            val targetSlug = if (targetType == CalendarEventTargetType.ALL) {
                "all"
            } else {
                val sanitized = cleanTargetVal.orEmpty()
                    .lowercase()
                    .replace(Regex("[^a-z0-9]+"), "_")
                    .trim('_')
                    .take(24)
                    .ifEmpty { "group" }
                "${targetType.raw}_$sanitized"
            }

            val existingIds = runCatching {
                db.collection("calendar_events").get().await().documents.map { it.id }.toSet()
            }.getOrDefault(emptySet())

            val batch = db.batch()
            for (dk in uniqueDates) {
                val docId = "no_school_${dk.replace("-", "_")}_$targetSlug".take(120)
                val ref = db.collection("calendar_events").document(docId)
                val year = dk.take(4).toIntOrNull()?.coerceIn(2024, 2035) ?: 2026
                val desc = "Marked as No School for $audienceLabel".take(200)
                if (docId in existingIds) {
                    batch.update(
                        ref,
                        mapOf(
                            "title" to cleanReason,
                            "dateKey" to dk,
                            "eventType" to CalendarEventType.SCHOOL_HOLIDAY.raw,
                            "academicYear" to year,
                            "description" to desc,
                            "targetType" to targetType.raw,
                            "targetValue" to (cleanTargetVal ?: ""),
                            "published" to true,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    val payload = mapOf(
                        "title" to cleanReason,
                        "dateKey" to dk,
                        "eventType" to CalendarEventType.SCHOOL_HOLIDAY.raw,
                        "academicYear" to year,
                        "description" to desc,
                        "targetType" to targetType.raw,
                        "targetValue" to cleanTargetVal,
                        "published" to true,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    ).filterValues { it != null }
                    batch.set(ref, payload)
                }
            }
            batch.commit().awaitOfflineAware()

            if (alsoPostNotice) {
                val noticeTargetType = when (targetType) {
                    CalendarEventTargetType.ALL -> NoticeTargetType.ALL
                    CalendarEventTargetType.GRADE -> NoticeTargetType.GRADE
                    CalendarEventTargetType.STREAM -> NoticeTargetType.STREAM
                    CalendarEventTargetType.CLASS -> NoticeTargetType.CLASS
                }
                val dateSummary = if (uniqueDates.size == 1) {
                    DateUtils.formatReadableShort(uniqueDates.first())
                } else {
                    "${DateUtils.formatReadableShort(uniqueDates.first())} – ${DateUtils.formatReadableShort(uniqueDates.last())} (${uniqueDates.size} days)"
                }
                val scopeSummary = if (cleanTargetVal != null) "for $cleanTargetVal" else "for everyone"
                saveNotice(
                    noticeId = null,
                    title = "No School: $dateSummary".take(120),
                    message = "$cleanReason — marked as No School $scopeSummary on the calendar.".take(1000),
                    category = NoticeCategory.SCHEDULE_CHANGE,
                    pinned = true,
                    targetType = noticeTargetType,
                    targetValue = cleanTargetVal,
                    eventDate = uniqueDates.first(),
                    urgent = true,
                    published = true
                )
            }
            scheduleSyncIfOffline()
            Result.success(uniqueDates.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "calendar_events")
            Result.failure(e)
        }
    }

    suspend fun deleteCalendarEvent(eventId: String): Result<Unit> {
        val path = "calendar_events/$eventId"
        return try {
            requireUserId()
            val cleanId = eventId.trim()
            require(cleanId.isNotEmpty()) { "Invalid event ID" }
            val isDefaultId = SriLankaCalendarDefaults.defaultEvents.any { it.id == cleanId }
            if (isDefaultId) {
                val docRef = db.collection("calendar_events").document(cleanId)
                val exists = runCatching { docRef.get().await().exists() }.getOrDefault(false)
                if (exists) {
                    docRef.update(
                        mapOf(
                            "published" to false,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).awaitOfflineAware()
                } else {
                    val defEv = SriLankaCalendarDefaults.defaultEvents.first { it.id == cleanId }
                    docRef.set(
                        mapOf(
                            "title" to defEv.title,
                            "dateKey" to defEv.dateKey,
                            "eventType" to defEv.eventType,
                            "academicYear" to defEv.academicYear,
                            "description" to defEv.description,
                            "published" to false,
                            "targetType" to CalendarEventTargetType.ALL.raw,
                            "targetAll" to true,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).awaitOfflineAware()
                }
            } else {
                db.collection("calendar_events").document(cleanId).delete().awaitOfflineAware()
            }
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun saveAcademicTerm(
        termId: String?,
        name: String,
        startDate: String,
        endDate: String,
        academicYear: Int,
        minEligibilityPercent: Int,
        active: Boolean
    ): Result<Unit> {
        val docRef = if (termId.isNullOrBlank()) {
            db.collection("academic_terms").document()
        } else {
            db.collection("academic_terms").document(termId)
        }
        val path = docRef.path
        return try {
            requireUserId()
            val cleanName = name.trim().take(60)
            require(cleanName.isNotEmpty()) { "Term name is required" }
            require(startDate.matches(Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$"))) { "Invalid start date" }
            require(endDate.matches(Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$"))) { "Invalid end date" }
            val exists = !termId.isNullOrBlank() && runCatching { docRef.get().await().exists() }.getOrDefault(false)
            if (exists) {
                docRef.update(
                    mapOf(
                        "name" to cleanName,
                        "startDate" to startDate,
                        "endDate" to endDate,
                        "academicYear" to academicYear.coerceIn(2024, 2035),
                        "minEligibilityPercent" to minEligibilityPercent.coerceIn(50, 100),
                        "active" to active,
                        "published" to true,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).awaitOfflineAware()
            } else {
                val payload = mapOf(
                    "name" to cleanName,
                    "startDate" to startDate,
                    "endDate" to endDate,
                    "academicYear" to academicYear.coerceIn(2024, 2035),
                    "minEligibilityPercent" to minEligibilityPercent.coerceIn(50, 100),
                    "active" to active,
                    "published" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).awaitOfflineAware()
            }
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteAcademicTerm(
        termId: String,
        currentDisplayedTerms: List<AcademicTerm> = emptyList()
    ): Result<Unit> {
        val path = "academic_terms/$termId"
        return try {
            requireUserId()
            val cleanId = termId.trim()
            require(cleanId.isNotEmpty()) { "Invalid term ID" }
            val existingDocs = runCatching {
                db.collection("academic_terms").get().await().documents
            }.getOrDefault(emptyList())

            if (existingDocs.isEmpty()) {
                val remaining = currentDisplayedTerms.filterNot { it.id == cleanId }
                require(remaining.isNotEmpty()) { "At least one term must remain" }
                val hasActive = remaining.any { it.active }
                val batch = db.batch()
                remaining.forEachIndexed { index, term ->
                    val ref = if (term.id.isNotBlank()) {
                        db.collection("academic_terms").document(term.id)
                    } else {
                        db.collection("academic_terms").document()
                    }
                    batch.set(
                        ref,
                        mapOf(
                            "name" to term.name.trim().take(60),
                            "startDate" to term.startDate,
                            "endDate" to term.endDate,
                            "academicYear" to term.academicYear.coerceIn(2024, 2035),
                            "minEligibilityPercent" to term.minEligibilityPercent.coerceIn(50, 100),
                            "active" to (term.active || (!hasActive && index == 0)),
                            "published" to true,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                batch.commit().awaitOfflineAware()
                scheduleSyncIfOffline()
                return Result.success(Unit)
            }

            val remainingDocs = existingDocs.filterNot { it.id == cleanId }
            require(remainingDocs.isNotEmpty()) { "At least one term must remain" }

            val batch = db.batch()
            batch.delete(db.collection("academic_terms").document(cleanId))
            val deletedWasActive = existingDocs.firstOrNull { it.id == cleanId }?.getBoolean("active") == true
            val anyRemainingActive = remainingDocs.any { it.getBoolean("active") == true }
            if (deletedWasActive || !anyRemainingActive) {
                val promoteDoc = remainingDocs.minByOrNull { it.getString("startDate") ?: "9999-12-31" }
                    ?: remainingDocs.first()
                batch.update(
                    promoteDoc.reference,
                    mapOf(
                        "active" to true,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().awaitOfflineAware()
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    /**
     * Atomically transitions the school to a new active term using a WriteBatch:
     * deactivates all previously active terms in Firestore, activates (or creates) the target term,
     * preserves all historical student attendance for Overall (G12 & G13), and optionally posts a pinned notice.
     */
    suspend fun rolloverActiveTerm(
        targetTerm: AcademicTerm,
        alsoPostNotice: Boolean
    ): Result<String> {
        return try {
            requireUserId()
            val cleanName = targetTerm.name.trim().take(60)
            require(cleanName.isNotEmpty()) { "Term name is required" }
            require(targetTerm.startDate.matches(Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$"))) { "Invalid start date" }
            require(targetTerm.endDate.matches(Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$"))) { "Invalid end date" }
            require(targetTerm.startDate <= targetTerm.endDate) { "End date must be on or after start date" }

            val existingDocs = runCatching {
                db.collection("academic_terms").get().await().documents
            }.getOrDefault(emptyList())
            val existingIds = existingDocs.map { it.id }.toSet()

            val targetDocRef = if (targetTerm.id.isNotBlank()) {
                db.collection("academic_terms").document(targetTerm.id)
            } else {
                db.collection("academic_terms").document()
            }
            val targetId = targetDocRef.id
            val year = targetTerm.startDate.take(4).toIntOrNull()?.coerceIn(2024, 2035)
                ?: targetTerm.academicYear.coerceIn(2024, 2035)
            val eligibility = targetTerm.minEligibilityPercent.coerceIn(50, 100)

            val batch = db.batch()
            // Deactivate all other stored terms
            for (doc in existingDocs) {
                if (doc.id != targetId && doc.getBoolean("active") == true) {
                    batch.update(
                        doc.reference,
                        mapOf(
                            "active" to false,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }

            if (targetId in existingIds) {
                batch.update(
                    targetDocRef,
                    mapOf(
                        "name" to cleanName,
                        "startDate" to targetTerm.startDate,
                        "endDate" to targetTerm.endDate,
                        "academicYear" to year,
                        "minEligibilityPercent" to eligibility,
                        "active" to true,
                        "published" to true,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.set(
                    targetDocRef,
                    mapOf(
                        "name" to cleanName,
                        "startDate" to targetTerm.startDate,
                        "endDate" to targetTerm.endDate,
                        "academicYear" to year,
                        "minEligibilityPercent" to eligibility,
                        "active" to true,
                        "published" to true,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            batch.commit().awaitOfflineAware()

            if (alsoPostNotice) {
                saveNotice(
                    noticeId = null,
                    title = "Welcome to $cleanName!".take(120),
                    message = "$cleanName (${DateUtils.formatReadableShort(targetTerm.startDate)} – ${DateUtils.formatReadableShort(targetTerm.endDate)}) is now active. Your Overall (G12 & 13) attendance history is preserved while Term tracking starts fresh!".take(1000),
                    category = NoticeCategory.NORMAL_NOTE,
                    pinned = true,
                    targetType = NoticeTargetType.ALL,
                    targetValue = null,
                    eventDate = targetTerm.startDate,
                    urgent = false,
                    published = true
                )
            }

            scheduleSyncIfOffline()
            Result.success(cleanName)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "academic_terms")
            Result.failure(e)
        }
    }

    suspend fun saveAppSettings(settings: AppSettings): Result<Unit> {
        val path = "app_settings/global"
        return try {
            requireUserId()
            val payload = mapOf(
                "defaultEligibilityPercent" to settings.defaultEligibilityPercent.coerceIn(50, 100),
                "defaultReminderHour" to settings.defaultReminderHour.coerceIn(0, 23),
                "defaultReminderMinute" to settings.defaultReminderMinute.coerceIn(0, 59),
                "currentAcademicYear" to settings.currentAcademicYear.coerceIn(2024, 2035),
                "al2026ExamDate" to settings.al2026ExamDate,
                "al2027ExamDate" to settings.al2027ExamDate,
                "al2028ExamDate" to settings.al2028ExamDate,
                "nextDayPollEnabled" to settings.nextDayPollEnabled,
                "schoolStartDate" to (settings.validSchoolStartDate ?: ""),
                "directApkDownloadUrl" to (settings.validDirectApkDownloadUrl ?: ""),
                "directApkVersion" to (settings.cleanDirectApkVersion ?: ""),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("app_settings").document("global").set(payload).awaitOfflineAware()
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // --- PRESENCE, COMMUNITY COUNTER & ADMIN BROADCAST NOTIFICATIONS ---

    private suspend fun incrementCommunityAccountCountBestEffort() {
        val ref = db.collection("app_stats").document("community")
        try {
            val snap = withTimeoutOrNull(4_000L) { ref.get().await() }
            if (snap != null && snap.exists()) {
                ref.update(
                    mapOf(
                        "totalAccounts" to FieldValue.increment(1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).awaitOfflineAware()
            } else {
                ref.set(
                    mapOf(
                        "totalAccounts" to 1,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).awaitOfflineAware()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("AttendanceRepo", "Best-effort community counter increment skipped: ${e.message}")
        }
    }

    suspend fun syncCommunityAccountCountAdmin(totalAccounts: Int): Result<Unit> {
        val path = "app_stats/community"
        return try {
            requireUserId()
            val cleanCount = totalAccounts.coerceIn(0, 100_000)
            val ref = db.collection("app_stats").document("community")
            val payload = mapOf(
                "totalAccounts" to cleanCount,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val exists = runCatching { withTimeoutOrNull(3_000L) { ref.get().await().exists() } ?: false }.getOrDefault(false)
            if (exists) {
                ref.update(payload).awaitOfflineAware()
            } else {
                ref.set(payload).awaitOfflineAware()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updatePresence(userId: String, onlineNow: Boolean): Result<Unit> {
        val path = "users/$userId"
        return try {
            if (auth.currentUser?.uid != userId) return Result.success(Unit)
            val ref = db.collection("users").document(userId)
            ref.update(
                mapOf(
                    "onlineNow" to onlineNow,
                    "appVersionName" to BuildConfig.VERSION_NAME.take(40),
                    "appVersionCode" to BuildConfig.VERSION_CODE,
                    "lastSeenAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).awaitOfflineAware()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            // Ignore NOT_FOUND before first-time setup completes
            if (e.code == FirebaseFirestoreException.Code.NOT_FOUND) {
                Result.success(Unit)
            } else {
                Log.w("AttendanceRepo", "Presence update skipped: ${e.message}")
                Result.failure(e)
            }
        } catch (e: Exception) {
            Log.w("AttendanceRepo", "Presence update skipped: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun sendBroadcastNotification(
        title: String,
        message: String,
        targetAll: Boolean,
        targetGrades: List<String>,
        targetStreams: List<String>,
        targetClasses: List<String>,
        targetUserIds: List<String>,
        audienceSummary: String
    ): Result<Unit> {
        val docRef = db.collection("broadcast_notifications").document()
        val path = docRef.path
        return try {
            requireUserId()
            val cleanTitle = title.trim().take(120)
            val cleanMessage = message.trim().take(1000)
            require(cleanTitle.isNotEmpty()) { "Notification header is required" }
            require(cleanMessage.isNotEmpty()) { "Notification content is required" }

            val cleanGrades = if (targetAll) emptyList() else targetGrades.map { it.trim().take(60) }.filter { it.isNotEmpty() }.distinct().take(10)
            val cleanStreams = if (targetAll) emptyList() else targetStreams.map { it.trim().take(60) }.filter { it.isNotEmpty() }.distinct().take(10)
            val cleanClasses = if (targetAll) emptyList() else targetClasses.map { it.trim().take(60) }.filter { it.isNotEmpty() }.distinct().take(30)
            val cleanUsers = if (targetAll) emptyList() else targetUserIds.map { it.trim().take(60) }.filter { it.isNotEmpty() }.distinct().take(50)

            require(targetAll || cleanGrades.isNotEmpty() || cleanStreams.isNotEmpty() || cleanClasses.isNotEmpty() || cleanUsers.isNotEmpty()) {
                "Select at least one target audience"
            }

            val cleanSummary = audienceSummary.trim().ifEmpty { "All Students" }.take(200)
            val senderEmail = auth.currentUser?.email?.trim()?.take(120)?.ifEmpty { "admin@80endance.app" }
                ?: "admin@80endance.app"

            val payload = mapOf(
                "title" to cleanTitle,
                "message" to cleanMessage,
                "targetAll" to targetAll,
                "targetGrades" to cleanGrades,
                "targetStreams" to cleanStreams,
                "targetClasses" to cleanClasses,
                "targetUserIds" to cleanUsers,
                "audienceSummary" to cleanSummary,
                "sentByEmail" to senderEmail,
                "createdAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).awaitOfflineAware()
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteBroadcastNotification(notificationId: String): Result<Unit> {
        val path = "broadcast_notifications/$notificationId"
        return try {
            requireUserId()
            db.collection("broadcast_notifications").document(notificationId).delete().awaitOfflineAware()
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun flushPendingWrites(): Result<Unit> {
        return try {
            if (!SyncScheduler.isNetworkAvailable(appContext)) {
                SyncScheduler.scheduleBackgroundSync(appContext)
                return Result.success(Unit)
            }
            withTimeoutOrNull(8_000L) {
                db.waitForPendingWrites().await()
            }
            _hasPendingWrites.value = false
            LocalPreferencesStore(appContext).markSyncedNow()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SyncScheduler.scheduleBackgroundSync(appContext)
            Result.failure(e)
        }
    }

    /**
     * When offline, Firestore persists writes to local disk cache immediately, while the
     * returned Task resolves only when acknowledged by the server. Wait briefly when online
     * so offline writes return seamlessly without freezing the UI!
     */
    private suspend fun <T> com.google.android.gms.tasks.Task<T>.awaitOfflineAware() {
        if (SyncScheduler.isNetworkAvailable(appContext)) {
            val completed = withTimeoutOrNull(4_000L) {
                this@awaitOfflineAware.await()
                true
            }
            if (completed == null) {
                _hasPendingWrites.value = true
                SyncScheduler.scheduleBackgroundSync(appContext)
            }
        } else {
            _hasPendingWrites.value = true
            SyncScheduler.scheduleBackgroundSync(appContext)
        }
    }

    private fun scheduleSyncIfOffline() {
        if (!SyncScheduler.isNetworkAvailable(appContext)) {
            SyncScheduler.scheduleBackgroundSync(appContext)
        }
    }

    private fun logStreamErrorIfActive(
        error: Throwable,
        operationType: OperationType,
        path: String,
        expectedUid: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) return
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
    }

    // --- GUEST / OBSERVER MODE & BLOCKED EMAIL MANAGEMENT (ADMIN) ---

    fun observeIsEmailBlocked(email: String): Flow<Boolean> = flow {
        val uid = auth.currentUser?.uid.orEmpty()
        val cleanEmail = email.trim().lowercase()
        if (uid.isBlank() || cleanEmail.length < 3 || !cleanEmail.contains('@')) {
            emit(false)
            return@flow
        }
        val path = "blocked_emails/$cleanEmail"
        emitAll(
            db.collection("blocked_emails").document(cleanEmail)
                .snapshots()
                .map { snapshot -> snapshot.exists() }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.GET, path, uid)
                    emit(false)
                }
        )
    }

    fun observeBlockedEmailsAdmin(): Flow<List<BlockedEmailEntry>> = flow {
        val uid = requireUserId()
        val path = "blocked_emails"
        emitAll(
            db.collection("blocked_emails")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        BlockedEmailEntry::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.blockedAt?.seconds ?: 0L }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    /**
     * Marks or unmarks a user as a Guest / Observer (`guestObserver = true/false`).
     * When marked as a Guest / Observer, detaches their data from shared school-wide
     * collections (`student_trend_summaries`, `class_streak_entries`, and active `next_day_votes`),
     * while leaving all their personal records intact so the app continues to work identically
     * as a self-contained demo for teachers and old boys.
     */
    suspend fun setUserGuestObserverAdmin(
        targetUser: UserProfile,
        guestObserver: Boolean
    ): Result<Unit> {
        val targetUid = targetUser.userId.ifBlank { targetUser.id }
        val path = "users/$targetUid"
        return try {
            requireUserId()
            require(targetUid.isNotBlank()) { "Invalid user ID" }
            val updates = mutableMapOf<String, Any>(
                "guestObserver" to guestObserver,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (guestObserver) {
                updates["onlineNow"] = false
            }
            db.collection("users").document(targetUid).update(updates).awaitOfflineAware()
            if (guestObserver) {
                runCatching {
                    db.collection("student_trend_summaries").document(targetUid).delete().awaitOfflineAware()
                }
                runCatching {
                    db.collection("class_streak_entries").document(targetUid).delete().awaitOfflineAware()
                }
                val today = DateUtils.todayKey()
                val tomorrow = DateUtils.addDays(today, 1)
                listOf("${today}_$targetUid", "${tomorrow}_$targetUid").forEach { voteId ->
                    runCatching {
                        db.collection("next_day_votes").document(voteId).delete().awaitOfflineAware()
                    }
                }
            }
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteStudentTrendSummary(userId: String): Result<Unit> {
        if (userId.isBlank()) return Result.success(Unit)
        return try {
            db.collection("student_trend_summaries").document(userId).delete().awaitOfflineAware()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteClassStreakEntry(userId: String): Result<Unit> {
        if (userId.isBlank()) return Result.success(Unit)
        return try {
            db.collection("class_streak_entries").document(userId).delete().awaitOfflineAware()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Permanently removes a user's profile, subcollections (`attendance`, `attendance_periods`,
     * `personal_markers`), shared summaries/streaks/votes, and adds their lowercase email to
     * `/blocked_emails/{email}` so they cannot sign back in or write data.
     */
    suspend fun removeAndBlockUserAdmin(
        targetUser: UserProfile,
        reason: String? = null
    ): Result<Unit> {
        val targetUid = targetUser.userId.ifBlank { targetUser.id }
        val normalizedEmail = targetUser.email.trim().lowercase()
        val path = "blocked_emails/$normalizedEmail"
        return try {
            requireUserId()
            require(targetUid.isNotBlank()) { "Invalid user ID" }
            val adminEmail = auth.currentUser?.email?.trim()?.lowercase().orEmpty()
            require(normalizedEmail.isNotBlank() && normalizedEmail.contains('@')) {
                "User does not have a valid email address to block"
            }
            require(normalizedEmail != adminEmail) {
                "You cannot block your own administrator email"
            }

            // 1. Add email to /blocked_emails/{normalizedEmail} first so all writes from that user stop immediately
            val blockPayload = mutableMapOf<String, Any>(
                "email" to normalizedEmail,
                "userId" to targetUid.take(128),
                "displayName" to targetUser.fullName.take(100),
                "blockedByEmail" to adminEmail.ifBlank { "admin@80endance.app" }.take(120),
                "blockedAt" to FieldValue.serverTimestamp()
            )
            reason?.trim()?.take(200)?.takeIf { it.isNotEmpty() }?.let {
                blockPayload["reason"] = it
            }
            db.collection("blocked_emails").document(normalizedEmail)
                .set(blockPayload)
                .awaitOfflineAware()

            // 2. Delete user subcollections (attendance, attendance_periods, personal_markers)
            val userRef = db.collection("users").document(targetUid)
            for (subName in listOf("attendance", "attendance_periods", "personal_markers")) {
                runCatching {
                    val snap = withTimeoutOrNull(4_000L) { userRef.collection(subName).get().await() }
                    snap?.documents?.chunked(400)?.forEach { chunk ->
                        val b = db.batch()
                        chunk.forEach { doc -> b.delete(doc.reference) }
                        b.commit().awaitOfflineAware()
                    }
                }
            }

            // 3. Delete shared documents (trend summary, streak entry, recent poll votes)
            runCatching {
                db.collection("student_trend_summaries").document(targetUid).delete().awaitOfflineAware()
            }
            runCatching {
                db.collection("class_streak_entries").document(targetUid).delete().awaitOfflineAware()
            }
            val today = DateUtils.todayKey()
            val tomorrow = DateUtils.addDays(today, 1)
            listOf("${today}_$targetUid", "${tomorrow}_$targetUid").forEach { voteId ->
                runCatching {
                    db.collection("next_day_votes").document(voteId).delete().awaitOfflineAware()
                }
            }

            // 4. Delete the user profile document itself
            userRef.delete().awaitOfflineAware()
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun unblockEmailAdmin(email: String): Result<Unit> {
        val cleanEmail = email.trim().lowercase()
        val path = "blocked_emails/$cleanEmail"
        return try {
            requireUserId()
            require(cleanEmail.isNotBlank()) { "Invalid email" }
            db.collection("blocked_emails").document(cleanEmail).delete().awaitOfflineAware()
            scheduleSyncIfOffline()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}
