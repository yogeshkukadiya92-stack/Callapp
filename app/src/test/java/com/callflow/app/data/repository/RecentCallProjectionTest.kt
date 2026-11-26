package com.callflow.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.callflow.app.data.local.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RecentCallProjectionTest {
    @Test fun summariesLoadOnlyLatestNotesForVisibleCallsAndKeepFullHistory() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), CallFlowDatabase::class.java).build()
        try {
            val dao = db.dao()
            dao.upsertLeads((0 until 300).map { i -> LeadEntity("lead-$i", null, "Lead $i", null, null, "9000000000", "9000000000", "new", "user", null, null, i.toLong(), "user", 1) })
            dao.insertRemoteCalls((0 until 300).map { i -> CallEntity("call-$i", null, "lead-$i", "user", null, "9000000000", "OUTGOING", i.toLong(), null, i + 1L, null, "SYNCED") })
            dao.insertRemoteNotes((0 until 900).map { i -> NoteEntity("note-$i", "lead-${i / 3}", "call-${i / 3}", "Note $i", i.toLong(), "user", "device", "PENDING") })
            val notes = dao.observeRecentCallNotes().first()
            assertEquals(250, notes.size)
            assertEquals("Note 899", notes.first { it.callId == "call-299" }.body)
            assertFalse(notes.any { it.callId == "call-0" })
            assertEquals(3, dao.observeCallNotes("call-0").first().size)
            assertEquals(900, dao.observeAllCallNotes().first().size)
            val names = dao.observeRecentCallLeadNames().first()
            assertEquals(250, names.size)
            assertFalse(names.any { it.id == "lead-0" })
            dao.insertNote(NoteEntity("same-time-later", "lead-299", "call-299", "Latest edit", 899, "user", "device", "PENDING"))
            assertEquals("Latest edit", dao.observeRecentCallNotes().first().first { it.callId == "call-299" }.body)
            assertEquals("Latest edit", dao.observeLatestCallNotePreview("call-299").first())
            val longNote = "Detailed history ".repeat(300)
            dao.insertNote(NoteEntity("long-latest", "lead-299", "call-299", longNote, 900, "user", "device", "PENDING"))
            assertEquals(longNote.take(500), dao.observeLatestCallNotePreview("call-299").first())
            assertEquals(longNote, dao.observeCallNotes("call-299").first().first().body)
            assertNull(dao.observeLatestCallNotePreview("missing-call").first())
        } finally { db.close() }
    }
}
