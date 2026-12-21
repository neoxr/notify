package com.neoxr.notify.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadFolderTest {
    @Test fun readableFolderLabels(){
        val id=AppStrings("id")
        assertEquals(FolderLabel("Dir","Penyimpanan internal"),storageLabel("primary:Dir",id))
        assertEquals(FolderLabel("Media","Penyimpanan internal  ›  Download"),storageLabel("primary:Download/Media",id))
        assertEquals(FolderLabel("Internal storage"),storageLabel("primary:",AppStrings("en")))
        assertEquals(FolderLabel("Foto","Penyimpanan eksternal"),storageLabel("ABCD-1234:Foto",id))
    }
}
