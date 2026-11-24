package com.wifiproxy.core.net

import com.wifiproxy.core.diagnostics.FilterCategory
import java.net.InetAddress

data class FilterDecision(val allowed: Boolean, val category: FilterCategory? = null, val rule: String? = null)

/** The tagged list has exactly the same blocked-address union as the original flat CIDR list. */
class DestinationFilter private constructor(
    private val rules: List<BlockedRule>,
    @Suppress("UNUSED_PARAMETER") tagged: Unit,
) {
    private data class BlockedRule(val cidr: Cidr, val category: FilterCategory, val label: String?)
    constructor(blockedList: List<Cidr>) : this(blockedList.map { BlockedRule(it, FilterCategory.CUSTOM, null) }, Unit)

    fun isAllowed(address: InetAddress): Boolean = decide(address).allowed

    fun decide(address: InetAddress): FilterDecision {
        val bytes = address.address
        val mapped = bytes.size == 16 && bytes.take(10).all { it == 0.toByte() } &&
            bytes[10] == 0xff.toByte() && bytes[11] == 0xff.toByte()
        val normalized = if (mapped) InetAddress.getByAddress(bytes.copyOfRange(12, 16)) else address
        val match = rules.firstOrNull { it.cidr.contains(normalized) }
        return if (match == null) FilterDecision(true) else FilterDecision(false, match.category, match.label)
    }

    companion object {
        private val DEFAULT_BLOCKED = listOf(
            "0.0.0.0/8" to FilterCategory.RESERVED,
            "10.0.0.0/8" to FilterCategory.PRIVATE,
            "100.64.0.0/10" to FilterCategory.CGNAT,
            "127.0.0.0/8" to FilterCategory.LOOPBACK,
            "169.254.0.0/16" to FilterCategory.LINK_LOCAL,
            "172.16.0.0/12" to FilterCategory.PRIVATE,
            "192.168.0.0/16" to FilterCategory.PRIVATE,
            "192.0.0.0/24" to FilterCategory.RESERVED,
            "224.0.0.0/4" to FilterCategory.MULTICAST,
            "255.255.255.255/32" to FilterCategory.RESERVED,
            "::/96" to FilterCategory.RESERVED,
            "fc00::/7" to FilterCategory.PRIVATE,
            "fe80::/10" to FilterCategory.LINK_LOCAL,
            "ff00::/8" to FilterCategory.MULTICAST,
        ).map { (cidr, category) -> BlockedRule(Cidr.parse(cidr), category, cidr) }

        fun default(p2pSubnet: Cidr, hostAddresses: List<Cidr> = emptyList()): DestinationFilter =
            DestinationFilter(
                hostAddresses.map { BlockedRule(it, FilterCategory.HOST, null) } +
                    BlockedRule(p2pSubnet, FilterCategory.GROUP, null) + DEFAULT_BLOCKED,
                Unit,
            )
    }
}
