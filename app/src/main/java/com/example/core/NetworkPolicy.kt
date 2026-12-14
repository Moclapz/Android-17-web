package com.example.core

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * Port of relay/policy.go and local/public-address.mjs.
 * Allows connections strictly to public unicast addresses. Refuses loopback,
 * RFC1918 private, CGNAT (100.64.0.0/10), link-local, ULA, multicast, reserved,
 * documentation, benchmarking, 6to4, NAT64-embedded private IPv4, IPv4-mapped
 * private IPv6, and this Android device's own active network interface subnets.
 */
object NetworkPolicy {

    private data class CidrPrefix(val bytes: ByteArray, val prefixBits: Int) {
        fun contains(candidate: ByteArray): Boolean {
            if (candidate.size != bytes.size) return false
            val fullBytes = prefixBits / 8
            for (i in 0 until fullBytes) {
                if (candidate[i] != bytes[i]) return false
            }
            val remBits = prefixBits % 8
            if (remBits > 0) {
                val mask = (0xFF shl (8 - remBits)) and 0xFF
                if ((candidate[fullBytes].toInt() and mask) != (bytes[fullBytes].toInt() and mask)) {
                    return false
                }
            }
            return true
        }
    }

    private fun ipv4(a: Int, b: Int, c: Int, d: Int, bits: Int): CidrPrefix =
        CidrPrefix(byteArrayOf(a.toByte(), b.toByte(), c.toByte(), d.toByte()), bits)

    private fun ipv6(hexGroups: IntArray, bits: Int): CidrPrefix {
        val out = ByteArray(16)
        for (i in 0 until 8) {
            out[i * 2] = ((hexGroups[i] shr 8) and 0xFF).toByte()
            out[i * 2 + 1] = (hexGroups[i] and 0xFF).toByte()
        }
        return CidrPrefix(out, bits)
    }

    private val refusedV4 = listOf(
        ipv4(0, 0, 0, 0, 8),        // this network
        ipv4(10, 0, 0, 0, 8),       // RFC1918 private
        ipv4(100, 64, 0, 0, 10),    // shared address space (CGNAT)
        ipv4(127, 0, 0, 0, 8),      // loopback
        ipv4(169, 254, 0, 0, 16),   // link-local
        ipv4(172, 16, 0, 0, 12),    // RFC1918 private
        ipv4(192, 0, 0, 0, 24),     // IETF protocol assignments
        ipv4(192, 0, 2, 0, 24),     // TEST-NET-1 documentation
        ipv4(192, 88, 99, 0, 24),   // 6to4 relay anycast
        ipv4(192, 168, 0, 0, 16),   // RFC1918 private
        ipv4(198, 18, 0, 0, 15),    // benchmarking
        ipv4(198, 51, 100, 0, 24),  // TEST-NET-2 documentation
        ipv4(203, 0, 113, 0, 24),   // TEST-NET-3 documentation
        ipv4(224, 0, 0, 0, 4),      // multicast
        ipv4(240, 0, 0, 0, 4)       // reserved & broadcast
    )

    private val globalV6 = ipv6(intArrayOf(0x2000, 0, 0, 0, 0, 0, 0, 0), 3)
    private val nat64V6 = ipv6(intArrayOf(0x0064, 0xff9b, 0, 0, 0, 0, 0, 0), 96)
    private val v4MappedV6 = ipv6(intArrayOf(0, 0, 0, 0, 0, 0xffff, 0, 0), 96)

    private val refusedV6InGlobal = listOf(
        ipv6(intArrayOf(0x2001, 0x0000, 0, 0, 0, 0, 0, 0), 23), // IETF protocol assignments
        ipv6(intArrayOf(0x2001, 0x0db8, 0, 0, 0, 0, 0, 0), 32), // documentation
        ipv6(intArrayOf(0x2002, 0x0000, 0, 0, 0, 0, 0, 0), 16), // 6to4
        ipv6(intArrayOf(0x3fff, 0x0000, 0, 0, 0, 0, 0, 0), 20)  // documentation
    )

    private fun ownSubnets(): List<CidrPrefix> {
        val result = mutableListOf<CidrPrefix>()
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return result
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                for (ifAddr in iface.interfaceAddresses) {
                    val addr = ifAddr.address ?: continue
                    val raw = addr.address ?: continue
                    val prefixLen = ifAddr.networkPrefixLength.toInt()
                    when (raw.size) {
                        4 -> {
                            val bits = if (prefixLen in 1..32) prefixLen else 32
                            result.add(CidrPrefix(raw, bits))
                        }
                        16 -> {
                            val bits = if (prefixLen in 1..64) prefixLen else 64
                            result.add(CidrPrefix(raw, bits))
                        }
                    }
                }
            }
        } catch (_: Throwable) {
            // If interface inspection fails, rely on static refused lists
        }
        return result
    }

    fun isPublicAddress(address: InetAddress): Boolean =
        isPublicAddressInternal(address, ownSubnets())

    private fun isPublicAddressInternal(address: InetAddress, own: List<CidrPrefix>): Boolean {
        val raw = address.address ?: return false
        return when (raw.size) {
            4 -> isPublicV4(raw, own)
            16 -> {
                if (v4MappedV6.contains(raw) || nat64V6.contains(raw)) {
                    val embeddedV4 = raw.copyOfRange(12, 16)
                    isPublicV4(embeddedV4, own)
                } else {
                    if (!globalV6.contains(raw)) return false
                    if (refusedV6InGlobal.any { it.contains(raw) }) return false
                    own.none { it.bytes.size == 16 && it.contains(raw) }
                }
            }
            else -> false
        }
    }

    private fun isPublicV4(raw: ByteArray, own: List<CidrPrefix>): Boolean {
        if (refusedV4.any { it.contains(raw) }) return false
        return own.none { it.bytes.size == 4 && it.contains(raw) }
    }

    /**
     * Resolves [host] and returns the first address that passes [isPublicAddress].
     * Prefers IPv4 when available for compatibility on mobile carrier networks.
     * Returns null if DNS resolves only to private/refused addresses (EBLOCKED).
     */
    fun resolvePublicAddress(host: String): InetAddress? {
        val trimmed = host.trim().removePrefix("[").removeSuffix("]")
        if (trimmed.isEmpty() || trimmed.length > 255) return null
        val all = InetAddress.getAllByName(trimmed)
        if (all.isEmpty()) return null
        val own = ownSubnets()
        val allowed = all.filter { isPublicAddressInternal(it, own) }
        if (allowed.isEmpty()) return null
        return allowed.firstOrNull { it is Inet4Address } ?: allowed.firstOrNull { it is Inet6Address }
    }
}
