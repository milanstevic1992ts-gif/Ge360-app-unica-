package it.edilmilan.ge360.giornata

import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

/** Backup row mapping; historical rate fallback is intentionally unchanged. */
internal object DailyJsonCodec {
    fun sessionToJson(r: WorkSession) = JSONObject()
        .put("ge360Id", r.ge360Id).put("personnelId", r.personnelId).put("jobsiteId", r.jobsiteId)
        .put("jobsiteCode", r.jobsiteCode).put("jobsiteTitle", r.jobsiteTitle).put("workDate", r.workDate)
        .put("collaborator", r.collaborator).put("hourlyRate", r.hourlyRate).put("startedAt", r.startedAt)
        .put("endedAt", r.endedAt).put("note", r.note).put("createdAt", r.createdAt).put("updatedAt", r.updatedAt)

    fun reportToJson(r: DailyReport) = JSONObject()
        .put("ge360Id", r.ge360Id).put("jobsiteId", r.jobsiteId).put("jobsiteCode", r.jobsiteCode).put("jobsiteTitle", r.jobsiteTitle)
        .put("workDate", r.workDate).put("doneToday", r.doneToday).put("nextSteps", r.nextSteps).put("issues", r.issues)
        .put("materialsNeeded", r.materialsNeeded).put("notes", r.notes).put("closed", r.closed).put("createdAt", r.createdAt).put("updatedAt", r.updatedAt)

    fun personnelToJson(r: PersonnelRecord) = JSONObject()
        .put("ge360Id", r.ge360Id).put("name", r.name).put("role", r.role).put("hourlyRate", r.hourlyRate)
        .put("phone", r.phone).put("note", r.note).put("active", r.active).put("createdAt", r.createdAt).put("updatedAt", r.updatedAt)

    fun assignmentToJson(r: PersonnelAssignment) = JSONObject()
        .put("ge360Id", r.ge360Id).put("personnelId", r.personnelId).put("personnelName", r.personnelName)
        .put("jobsiteId", r.jobsiteId).put("jobsiteCode", r.jobsiteCode).put("jobsiteTitle", r.jobsiteTitle).put("workDate", r.workDate)
        .put("plannedMinutes", r.plannedMinutes).put("hourlyRate", r.hourlyRate).put("note", r.note).put("status", r.status)
        .put("createdAt", r.createdAt).put("updatedAt", r.updatedAt)

    fun sessionFromJson(o: JSONObject, legacyRate: Double) = WorkSession(
        ge360Id = o.optString("ge360Id", UUID.randomUUID().toString()), personnelId = o.optString("personnelId", ""),
        jobsiteId = o.optString("jobsiteId", ""), jobsiteCode = o.optString("jobsiteCode", ""), jobsiteTitle = o.optString("jobsiteTitle", ""),
        workDate = o.optString("workDate", LocalDate.now().toString()), collaborator = o.optString("collaborator", "Milan"),
        hourlyRate = if (o.has("hourlyRate")) o.optDouble("hourlyRate", 0.0).coerceAtLeast(0.0) else legacyRate,
        startedAt = o.optLong("startedAt", System.currentTimeMillis()), endedAt = o.optLong("endedAt", 0), note = o.optString("note", ""),
        createdAt = o.optLong("createdAt", System.currentTimeMillis()), updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
    )

    fun reportFromJson(o: JSONObject) = DailyReport(
        ge360Id = o.optString("ge360Id", UUID.randomUUID().toString()), jobsiteId = o.optString("jobsiteId", ""),
        jobsiteCode = o.optString("jobsiteCode", ""), jobsiteTitle = o.optString("jobsiteTitle", ""), workDate = o.optString("workDate", LocalDate.now().toString()),
        doneToday = o.optString("doneToday", ""), nextSteps = o.optString("nextSteps", ""), issues = o.optString("issues", ""),
        materialsNeeded = o.optString("materialsNeeded", ""), notes = o.optString("notes", ""), closed = o.optBoolean("closed", false),
        createdAt = o.optLong("createdAt", System.currentTimeMillis()), updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
    )

    fun personnelFromJson(o: JSONObject) = PersonnelRecord(
        ge360Id = o.optString("ge360Id", UUID.randomUUID().toString()), name = o.optString("name", ""),
        role = o.optString("role", "Collaboratore"), hourlyRate = o.optDouble("hourlyRate", 0.0).coerceAtLeast(0.0),
        phone = o.optString("phone", ""), note = o.optString("note", ""), active = o.optBoolean("active", true),
        createdAt = o.optLong("createdAt", System.currentTimeMillis()), updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
    )

    fun assignmentFromJson(o: JSONObject) = PersonnelAssignment(
        ge360Id = o.optString("ge360Id", UUID.randomUUID().toString()), personnelId = o.optString("personnelId", ""),
        personnelName = o.optString("personnelName", ""), jobsiteId = o.optString("jobsiteId", ""),
        jobsiteCode = o.optString("jobsiteCode", ""), jobsiteTitle = o.optString("jobsiteTitle", ""),
        workDate = o.optString("workDate", LocalDate.now().toString()), plannedMinutes = o.optInt("plannedMinutes", 480).coerceIn(15, 24 * 60),
        hourlyRate = o.optDouble("hourlyRate", 0.0).coerceAtLeast(0.0), note = o.optString("note", ""),
        status = o.optString("status", PersonnelAssignment.STATUS_PLANNED),
        createdAt = o.optLong("createdAt", System.currentTimeMillis()), updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
    )
}
