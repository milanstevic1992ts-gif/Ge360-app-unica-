package it.edilmilan.ge360.preventivi

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Native backup row format. Preserve field order, defaults and stored totals. */
internal object EstimateJsonCodec {
    fun recordToJson(r:EstimateRecord)=JSONObject().apply{put("ge360Id",r.ge360Id);put("legacyId",r.legacyId);put("number",r.number);put("clientId",r.clientId);put("clientGe360Id",r.clientGe360Id);put("clientName",r.clientName);put("jobsiteId",r.jobsiteId);put("jobsiteCode",r.jobsiteCode);put("jobsiteTitle",r.jobsiteTitle);put("title",r.title);put("workType",r.workType);put("status",r.status);put("documentType",r.documentType);put("validityDays",r.validityDays);put("generalDescription",r.generalDescription);put("materialsIncluded",r.materialsIncluded);put("materialsClient",r.materialsClient);put("exclusions",r.exclusions);put("finalNotes",r.finalNotes);put("discountType",r.discountType);put("discountValue",r.discountValue);put("surchargeType",r.surchargeType);put("surchargeValue",r.surchargeValue);put("rounding",r.rounding);put("calculationVersion",r.calculationVersion);put("subtotal",r.subtotal);put("finalTotal",r.finalTotal);put("createdAt",r.createdAt);put("updatedAt",r.updatedAt);putClientPlace(this,r);put("items",JSONArray().apply{r.items.forEach{put(itemToJson(it))}})}
    /** Nome, cognome e luogo dei lavori sono facoltativi: scritti solo se presenti,
     * così backup e snapshot dei preventivi già esistenti non cambiano. */
    fun putClientPlace(o:JSONObject,r:EstimateRecord){
        if(r.clientFirstName.isNotEmpty())o.put("clientFirstName",r.clientFirstName)
        if(r.clientLastName.isNotEmpty())o.put("clientLastName",r.clientLastName)
        if(r.workAddress.isNotEmpty())o.put("workAddress",r.workAddress)
        if(r.surveyId.isNotBlank()) {
            o.put("surveyId",r.surveyId)
            o.put("surveyTitle",r.surveyTitle)
        }
        if(r.workFloor.isNotEmpty())o.put("workFloor",r.workFloor)
    }
    fun recordFromJson(o:JSONObject)=EstimateRecord(calculationVersion=readCalculationVersion(o),subtotal=o.optDouble("subtotal",0.0),finalTotal=o.optDouble("finalTotal",0.0),ge360Id=o.optString("ge360Id",UUID.randomUUID().toString()),legacyId=o.optString("legacyId",""),number=o.optString("number",""),clientId=o.optLong("clientId",0),clientGe360Id=o.optString("clientGe360Id",""),clientName=o.optString("clientName",""),jobsiteId=o.optString("jobsiteId",""),jobsiteCode=o.optString("jobsiteCode",""),jobsiteTitle=o.optString("jobsiteTitle",""),title=o.optString("title",""),workType=o.optString("workType",""),status=o.optString("status",EstimateStatuses.DRAFT),documentType=o.optString("documentType","Provvisorio"),validityDays=o.optInt("validityDays",30),generalDescription=o.optString("generalDescription",""),materialsIncluded=o.optString("materialsIncluded",""),materialsClient=o.optString("materialsClient",""),exclusions=o.optString("exclusions",""),finalNotes=o.optString("finalNotes",""),discountType=o.optString("discountType","none"),discountValue=o.optDouble("discountValue",0.0),surchargeType=o.optString("surchargeType","none"),surchargeValue=o.optDouble("surchargeValue",0.0),rounding=o.optDouble("rounding",0.0),createdAt=o.optLong("createdAt",System.currentTimeMillis()),updatedAt=o.optLong("updatedAt",System.currentTimeMillis()),clientFirstName=o.optString("clientFirstName",""),clientLastName=o.optString("clientLastName",""),workAddress=o.optString("workAddress",""),workFloor=o.optString("workFloor",""),surveyId=o.optString("surveyId",""),surveyTitle=o.optString("surveyTitle",""),items=mutableListOf<EstimateItem>().apply{val a=o.optJSONArray("items")?:JSONArray();for(i in 0 until a.length())add(itemFromJson(a.getJSONObject(i)))})
    private fun readCalculationVersion(o: JSONObject): Int {
        if (!o.has("calculationVersion")) return 1
        val value = o.get("calculationVersion")
        require(value is Number && value.toString() in setOf("1", "2")) { "Versione economica backup non supportata" }
        return value.toString().toInt()
    }
    fun itemToJson(i:EstimateItem)=JSONObject().apply{put("ge360Id",i.ge360Id);put("priceListCode",i.priceListCode);put("section",i.section);put("room",i.room);put("category",i.category);put("name",i.name);put("description",i.description);put("quantity",i.quantity);put("unit",i.unit);put("unitPrice",i.unitPrice);put("priceMode",i.priceMode);put("included",i.included);put("optional",i.optional);put("internalNote",i.internalNote);put("total",i.total)}
    fun itemFromJson(o:JSONObject)=EstimateItem(total=o.optDouble("total",0.0),ge360Id=o.optString("ge360Id",UUID.randomUUID().toString()),priceListCode=o.optString("priceListCode",""),section=o.optString("section","Resto della casa"),room=o.optString("room",""),category=o.optString("category","Personalizzate"),name=o.optString("name","Lavorazione"),description=o.optString("description",""),quantity=o.optDouble("quantity",1.0),unit=o.optString("unit","corpo"),unitPrice=o.optDouble("unitPrice",0.0),priceMode=o.optString("priceMode","unit"),included=o.optBoolean("included",true),optional=o.optBoolean("optional",false),internalNote=o.optString("internalNote",""))
    fun priceToJson(p:PriceEntry)=JSONObject().apply{put("code",p.code);put("name",p.name);put("category",p.category);put("unit",p.unit);if(p.suggestedPrice==null)put("suggestedPrice",JSONObject.NULL)else put("suggestedPrice",p.suggestedPrice);put("priceMode",p.priceMode);put("active",p.active)}
    fun priceFromJson(o:JSONObject)=PriceEntry(code=o.optString("code",""),name=o.optString("name","Lavorazione"),category=o.optString("category","Personalizzate"),unit=o.optString("unit","corpo"),suggestedPrice=if(o.has("suggestedPrice")&&!o.isNull("suggestedPrice"))o.optDouble("suggestedPrice")else null,priceMode=o.optString("priceMode","unit"),active=o.optBoolean("active",true))
}
