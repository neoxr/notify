package com.neoxr.notify.ui

import org.junit.Assert.*
import org.junit.Test

class ChatFollowTest {
    @Test fun newMessagesKeepFollowingThroughABurst() {
        assertTrue(shouldFollowTail(2,1,away=false,following=false,mine=false,blocked=false))
        // The next message arrives while the previous scroll is still in progress.
        assertTrue(shouldFollowTail(3,2,away=true,following=true,mine=false,blocked=false))
    }

    @Test fun readingOlderMessagesKeepsTheJumpButton() {
        assertFalse(shouldFollowTail(3,2,away=true,following=false,mine=false,blocked=false))
        assertTrue(shouldFollowTail(3,2,away=true,following=false,mine=true,blocked=false))
    }

    @Test fun previewSelectionEditsAndDeletionDoNotTriggerScrolling() {
        assertFalse(shouldFollowTail(3,2,false,true,true,true))
        assertFalse(shouldFollowTail(2,2,false,false,false,false))
        assertFalse(shouldFollowTail(1,2,false,false,false,false))
        assertFalse(shouldFollowTail(null,2,false,false,false,false))
    }
}
