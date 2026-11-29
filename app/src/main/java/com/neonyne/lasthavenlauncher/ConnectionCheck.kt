package com.neonyne.lasthavenlauncher

import java.io.IOException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.security.GeneralSecurityException
import javax.net.ssl.SSLException
import kotlinx.coroutines.withTimeoutOrNull

internal enum class DnsCheck {
  INVALID_URL,
  NO_NETWORK,
  PASSED,
  FAILED,
  TIMEOUT,
  UNAVAILABLE,
}

internal enum class HttpsCheck {
  SKIPPED,
  PASSED,
  HTTP_ERROR,
  TLS_ERROR,
  TIMEOUT,
  UNAVAILABLE,
}

internal data class ConnectionCheck(
  val dns: DnsCheck,
  val https: HttpsCheck = HttpsCheck.SKIPPED,
  val httpStatus: Int? = null,
  val responseMillis: Long? = null,
)

internal interface ConnectionProbe {
  suspend fun resolve(host: String): List<InetAddress>

  suspend fun httpsStatus(host: String, addresses: List<InetAddress>): Int
}

internal suspend fun checkConnection(
  gameUrl: String,
  probe: ConnectionProbe?,
  timeoutMillis: Long = 5_000,
): ConnectionCheck {
  val host =
    GameLaunchUrlPolicy.validatedHost(gameUrl) ?: return ConnectionCheck(DnsCheck.INVALID_URL)
  if (probe == null) return ConnectionCheck(DnsCheck.NO_NETWORK)

  val addresses =
    try {
      withTimeoutOrNull(timeoutMillis) { probe.resolve(host) }
        ?: return ConnectionCheck(DnsCheck.TIMEOUT)
    } catch (_: SecurityException) {
      return ConnectionCheck(DnsCheck.UNAVAILABLE)
    }
  if (addresses.isEmpty()) return ConnectionCheck(DnsCheck.FAILED)

  val start = System.nanoTime()
  return try {
    val status =
      withTimeoutOrNull(timeoutMillis) { probe.httpsStatus(host, addresses) }
        ?: return ConnectionCheck(DnsCheck.PASSED, HttpsCheck.TIMEOUT)
    ConnectionCheck(
      dns = DnsCheck.PASSED,
      https = if (status < 400) HttpsCheck.PASSED else HttpsCheck.HTTP_ERROR,
      httpStatus = status,
      responseMillis = (System.nanoTime() - start) / 1_000_000,
    )
  } catch (_: SocketTimeoutException) {
    ConnectionCheck(DnsCheck.PASSED, HttpsCheck.TIMEOUT)
  } catch (_: SSLException) {
    ConnectionCheck(DnsCheck.PASSED, HttpsCheck.TLS_ERROR)
  } catch (_: GeneralSecurityException) {
    ConnectionCheck(DnsCheck.PASSED, HttpsCheck.TLS_ERROR)
  } catch (_: IOException) {
    ConnectionCheck(DnsCheck.PASSED, HttpsCheck.UNAVAILABLE)
  } catch (_: SecurityException) {
    ConnectionCheck(DnsCheck.PASSED, HttpsCheck.UNAVAILABLE)
  }
}
