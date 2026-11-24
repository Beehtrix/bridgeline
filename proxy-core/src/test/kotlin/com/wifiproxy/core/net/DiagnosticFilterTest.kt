package com.wifiproxy.core.net

import com.wifiproxy.core.diagnostics.FilterCategory
import java.net.InetAddress
import kotlin.test.*

class DiagnosticFilterTest {
    private fun ip(text: String) = InetAddress.getByName(text)
    @Test fun `tagged decisions preserve blocking and redact dynamic addresses`() {
        val filter = DestinationFilter.default(Cidr.parse("192.168.49.0/24"), listOf(Cidr.parse("8.8.8.8/32")))
        val cases = listOf(
            "1.1.1.1" to null, "10.2.3.4" to FilterCategory.PRIVATE,
            "100.64.0.1" to FilterCategory.CGNAT, "127.0.0.1" to FilterCategory.LOOPBACK,
            "169.254.1.1" to FilterCategory.LINK_LOCAL, "224.0.0.1" to FilterCategory.MULTICAST,
            "192.168.49.3" to FilterCategory.GROUP, "8.8.8.8" to FilterCategory.HOST,
            "fc00::1" to FilterCategory.PRIVATE, "::ffff:10.0.0.1" to FilterCategory.PRIVATE,
        )
        for ((address, category) in cases) {
            val d = filter.decide(ip(address))
            assertEquals(category == null, d.allowed, address)
            assertEquals(filter.isAllowed(ip(address)), d.allowed)
            assertEquals(category, d.category, address)
            if (category in listOf(FilterCategory.GROUP, FilterCategory.HOST)) assertNull(d.rule)
        }
    }
}
