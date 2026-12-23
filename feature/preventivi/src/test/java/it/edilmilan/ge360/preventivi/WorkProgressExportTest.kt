package it.edilmilan.ge360.preventivi

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WorkProgressExportTest {
    @Test fun exportsOnlyTheAgreedFields() {
        val root = JSONObject(WorkProgressExport.json(
            listOf(WorkProgressExport.Item("i1", "e1", WorkProgress.DONE, 5)),
            listOf(WorkProgressExport.Change("i1", "e1", WorkProgress.TODO, WorkProgress.DONE, 5))))
        assertEquals("ge360.work-progress.v1", root.getString("schema"))
        assertEquals(setOf("itemGe360Id", "estimateGe360Id", "status", "updatedAt"),
            root.getJSONArray("items").getJSONObject(0).keySet())
        assertEquals(setOf("itemGe360Id", "estimateGe360Id", "previous", "status", "at"),
            root.getJSONArray("changes").getJSONObject(0).keySet())
    }

    @Test fun anEmptyArchiveKeepsBothLists() {
        val root = JSONObject(WorkProgressExport.json(emptyList(), emptyList()))
        assertEquals(0, root.getJSONArray("items").length())
        assertEquals(0, root.getJSONArray("changes").length())
    }
}
