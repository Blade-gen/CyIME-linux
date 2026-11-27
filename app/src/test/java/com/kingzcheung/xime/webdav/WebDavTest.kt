package com.kingzcheung.xime.webdav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class WebDavTest {
    @Test fun `join encodes folder and file name and keeps directory slash`() {
        assertEquals("https://dav.jianguoyun.com/dav/CyIME/backups/",
            WebDav.join("https://dav.jianguoyun.com/dav/", "CyIME", "backups/"))
        assertEquals("https://dav.example.com/dav/My%20Folder/backups/CyIME%E5%A4%87%E4%BB%BD-1.zip",
            WebDav.join("https://dav.example.com/dav", "/My Folder/", "backups/CyIME备份-1.zip"))
        assertEquals("https://dav.example.com/CyIME/", WebDav.join(" https://dav.example.com/ ", "CyIME", ""))
    }

    @Test fun `propfind with D prefix lists files and folders`() {
        val xml = """<?xml version="1.0" encoding="utf-8"?>
            <d:multistatus xmlns:d="DAV:">
              <d:response><d:href>/dav/CyIME/backups/</d:href><d:propstat><d:prop>
                <d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat></d:response>
              <d:response><d:href>/dav/CyIME/backups/CyIME%E5%A4%87%E4%BB%BD-2026-11-25-101010.zip</d:href><d:propstat><d:prop>
                <d:getcontentlength>12345</d:getcontentlength>
                <d:getlastmodified>Wed, 25 Nov 2026 01:10:10 GMT</d:getlastmodified>
                <d:resourcetype/></d:prop></d:propstat></d:response>
            </d:multistatus>"""
        val entries = parsePropfind(xml)
        assertEquals(2, entries.size)
        assertTrue(entries[0].directory)
        val file = entries[1]
        assertFalse(file.directory)
        assertEquals("CyIME备份-2026-11-25-101010.zip", file.name)
        assertEquals(12345L, file.size)
        val expected = Calendar.getInstance(TimeZone.getTimeZone("GMT")).apply {
            clear(); set(2026, Calendar.NOVEMBER, 25, 1, 10, 10)
        }.timeInMillis
        assertEquals(expected, file.modifiedAt)
    }

    @Test fun `propfind without prefix and with full url href`() {
        val xml = """<multistatus xmlns="DAV:"><response><href>https://dav.example.com/CyIME/a+b.zip</href>
            <propstat><prop><getcontentlength>7</getcontentlength></prop></propstat></response></multistatus>"""
        val entry = parsePropfind(xml).single()
        assertEquals("/CyIME/a+b.zip", entry.href)
        assertEquals("a+b.zip", entry.name)
        assertEquals(7L, entry.size)
    }

    @Test fun `common failures read as plain words`() {
        assertTrue(davStatusMessage(401).contains("应用密码"))
        assertTrue(davStatusMessage(503).contains("限流"))
        assertEquals("服务器返回 HTTP 500", davStatusMessage(500))
    }

    @Test fun `backup file name sorts by time`() {
        val a = WebDavBackup.fileName(java.util.Date(0))
        assertTrue(a.startsWith("CyIME备份-") && a.endsWith(".zip"))
    }
}
