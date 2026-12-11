package it.edilmilan.ge360.centrocantiere

import org.json.JSONObject
import org.json.JSONArray
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** References only: never copy inventory, personnel records or binary files. */
data class QuickTaskDetails(
    val personnelIds:List<String> = emptyList(),
    val priority:String="NORMAL",
    val startMinute:Int?=null,
    val durationMinutes:Int=0,
    val materialIds:List<String> = emptyList(),
    val documentIds:List<String> = emptyList(),
    val photoIds:List<String> = emptyList(),
    val reminderLead:Int?=null
) {
    fun validate(date:LocalDate?) {
        listOf(personnelIds,materialIds,documentIds,photoIds).forEach { ids ->
            require(ids.size<=50 && ids.distinct().size==ids.size && ids.all { runCatching { UUID.fromString(it).toString()==it }.getOrDefault(false) })
        }
        require(priority in listOf("LOW","NORMAL","HIGH","URGENT"))
        require(startMinute==null || (date!=null && startMinute in 0..1439))
        require(durationMinutes in 0..1440 && (durationMinutes==0 || (startMinute!=null && startMinute+durationMinutes<=1440)))
        require(reminderLead==null || (startMinute!=null && reminderLead in listOf(0,15,30,60,1440)))
    }
    fun reminderAt(date:LocalDate?,zone:ZoneId=ZoneId.systemDefault()):Long? =
        if(date==null || startMinute==null || reminderLead==null) null else
            date.atStartOfDay().plusMinutes(startMinute.toLong()).atZone(zone).toInstant().toEpochMilli()-reminderLead*60_000L
    fun timeLabel():String?=startMinute?.let { minute ->
        fun fmt(n:Int)="%02d:%02d".format(java.util.Locale.ROOT,n/60,n%60)
        fmt(minute)+if(durationMinutes>0) " – "+fmt(minute+durationMinutes) else ""
    }
    fun withoutTime()=copy(startMinute=null,durationMinutes=0,reminderLead=null)
    fun encode():String=JSONObject().apply {
        put("personnelIds",JSONArray(personnelIds));put("priority",priority)
        put("startMinute",startMinute ?: JSONObject.NULL);put("durationMinutes",durationMinutes)
        put("materialIds",JSONArray(materialIds));put("documentIds",JSONArray(documentIds));put("photoIds",JSONArray(photoIds))
        put("reminderLead",reminderLead ?: JSONObject.NULL)
    }.toString()
    companion object {
        fun decode(raw:String?):QuickTaskDetails {
            if(raw.isNullOrEmpty()) return QuickTaskDetails()
            require(raw.length<=16000)
            val o=JSONObject(raw)
            fun ids(key:String):List<String> { val a=o.getJSONArray(key);return (0 until a.length()).map { a.getString(it) } }
            fun integer(key:String)=if(o.isNull(key)) null else o.getInt(key)
            return QuickTaskDetails(ids("personnelIds"),o.getString("priority"),integer("startMinute"),o.getInt("durationMinutes"),
                ids("materialIds"),ids("documentIds"),ids("photoIds"),integer("reminderLead"))
        }
    }
}
