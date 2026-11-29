package com.neonyne.lasthavenlauncher

import java.net.ConnectException
import java.net.InetAddress
import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ConnectionCheckTest {
  private val address = InetAddress.getLoopbackAddress()

  @Test
  fun `uses the selected host and reports the HTTPS status and timing`() = runBlocking {
    val probe =
      probe(
        resolve = { host ->
          assertEquals("alt.lasthavens.com", host)
          listOf(address)
        },
        httpsStatus = { host, addresses ->
          assertEquals("alt.lasthavens.com", host)
          assertEquals(listOf(address), addresses)
          302
        },
      )

    val result = checkConnection(ALTERNATE_GAME_URL, probe)

    assertEquals(DnsCheck.PASSED, result.dns)
    assertEquals(HttpsCheck.PASSED, result.https)
    assertEquals(302, result.httpStatus)
    assertNotNull(result.responseMillis)
  }

  @Test
  fun `failed DNS skips HTTPS`() = runBlocking {
    assertEquals(
      ConnectionCheck(DnsCheck.FAILED),
      checkConnection(DEFAULT_GAME_URL, probe(resolve = { emptyList() })),
    )
  }

  @Test
  fun `DNS and HTTPS have separate deadlines`() = runBlocking {
    assertEquals(
      ConnectionCheck(DnsCheck.TIMEOUT),
      checkConnection(DEFAULT_GAME_URL, probe(resolve = { awaitCancellation() }), 50),
    )
    assertEquals(
      ConnectionCheck(DnsCheck.PASSED, HttpsCheck.TIMEOUT),
      checkConnection(DEFAULT_GAME_URL, probe(httpsStatus = { _, _ -> awaitCancellation() }), 50),
    )
    assertEquals(
      ConnectionCheck(DnsCheck.PASSED, HttpsCheck.TIMEOUT),
      checkConnection(
        DEFAULT_GAME_URL,
        probe(httpsStatus = { _, _ -> throw SocketTimeoutException() }),
      ),
    )
  }

  @Test
  fun `reports HTTP errors separately from TLS and connection failures`() = runBlocking {
    val httpError = checkConnection(DEFAULT_GAME_URL, probe(httpsStatus = { _, _ -> 503 }))
    assertEquals(DnsCheck.PASSED, httpError.dns)
    assertEquals(HttpsCheck.HTTP_ERROR, httpError.https)
    assertEquals(503, httpError.httpStatus)
    assertNotNull(httpError.responseMillis)

    assertEquals(
      ConnectionCheck(DnsCheck.PASSED, HttpsCheck.TLS_ERROR),
      checkConnection(
        DEFAULT_GAME_URL,
        probe(httpsStatus = { _, _ -> throw SSLHandshakeException("sensitive") }),
      ),
    )
    assertEquals(
      ConnectionCheck(DnsCheck.PASSED, HttpsCheck.UNAVAILABLE),
      checkConnection(
        DEFAULT_GAME_URL,
        probe(httpsStatus = { _, _ -> throw ConnectException("sensitive") }),
      ),
    )
  }

  @Test
  fun `rejects malformed or sensitive URLs before probing`() = runBlocking {
    val unusedProbe = probe(resolve = { error("Unexpected DNS query") })
    for (url in
      listOf(
        "https://[",
        "https://user:secret@lasthavens.com/play",
        "https://lasthavens.com/play?token=secret",
      )) {
      assertEquals(ConnectionCheck(DnsCheck.INVALID_URL), checkConnection(url, unusedProbe))
    }
  }

  @Test
  fun `reports missing network separately from failed DNS`() = runBlocking {
    assertEquals(ConnectionCheck(DnsCheck.NO_NETWORK), checkConnection(DEFAULT_GAME_URL, null))
  }

  private fun probe(
    resolve: suspend (String) -> List<InetAddress> = { listOf(address) },
    httpsStatus: suspend (String, List<InetAddress>) -> Int = { _, _ ->
      error("Unexpected HTTPS request")
    },
  ): ConnectionProbe =
    object : ConnectionProbe {
      override suspend fun resolve(host: String) = resolve.invoke(host)

      override suspend fun httpsStatus(host: String, addresses: List<InetAddress>) =
        httpsStatus.invoke(host, addresses)
    }
}
