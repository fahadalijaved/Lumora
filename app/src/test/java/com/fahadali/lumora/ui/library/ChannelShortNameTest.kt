package com.fahadali.lumora.ui.library

import org.junit.Assert.assertEquals
import org.junit.Test

/** W3-POLISH-A: Library's channel plates say the channel's short name, not two first letters. */
class ChannelShortNameTest {
    @Test fun namesWithANumberKeepIt() {
        assertEquals("BBC 1", ChannelShortName.of("BBC One HD"))
        assertEquals("BBC 2", ChannelShortName.of("BBC Two HD"))
        assertEquals("ITV 3", ChannelShortName.of("ITV 3"))
    }

    @Test fun otherwiseTheFirstWordUpToFour() {
        assertEquals("Sky", ChannelShortName.of("Sky Sports Main Event"))
        assertEquals("NBC", ChannelShortName.of("NBC"))
        assertEquals("Euro 1", ChannelShortName.of("Eurosport 1"))
    }

    @Test fun qualityTagsAndPrefixesNeverCount() {
        assertEquals("CNN", ChannelShortName.of("UK: CNN HD"))
        assertEquals("", ChannelShortName.of(""))
    }
}
