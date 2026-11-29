package com.neonyne.lasthavenlauncher

import android.content.Context
import android.net.ConnectivityManager
import android.net.DnsResolver
import android.net.Network
import android.net.NetworkCapabilities
import android.os.CancellationSignal
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine

private fun ConnectivityManager.hasNoInternetCapability(network: Network): Boolean =
  getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ==
    false

internal fun hasNoInternetNetwork(context: Context): Boolean {
  val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
  val network = manager.activeNetwork ?: return true
  return manager.hasNoInternetCapability(network)
}

internal suspend fun checkAndroidConnection(context: Context, gameUrl: String): ConnectionCheck {
  val manager =
    context.getSystemService(ConnectivityManager::class.java)
      ?: return ConnectionCheck(DnsCheck.UNAVAILABLE)
  val network = manager.activeNetwork?.takeUnless(manager::hasNoInternetCapability)
  return checkConnection(gameUrl, network?.let(::AndroidConnectionProbe))
}

private class AndroidConnectionProbe(private val network: Network) : ConnectionProbe {
  override suspend fun resolve(host: String): List<InetAddress> =
    suspendCancellableCoroutine { continuation ->
      val cancellation = CancellationSignal()
      continuation.invokeOnCancellation { cancellation.cancel() }
      DnsResolver.getInstance()
        .query(
          network,
          host,
          DnsResolver.FLAG_NO_CACHE_LOOKUP,
          { it.run() },
          cancellation,
          object : DnsResolver.Callback<List<InetAddress>> {
            override fun onAnswer(answer: List<InetAddress>, rcode: Int) {
              continuation.resume(if (rcode == 0) answer else emptyList())
            }

            override fun onError(error: DnsResolver.DnsException) {
              continuation.resume(emptyList())
            }
          },
        )
    }

  override suspend fun httpsStatus(host: String, addresses: List<InetAddress>): Int =
    suspendCancellableCoroutine { continuation ->
      val currentSocket = AtomicReference<Socket>()
      continuation.invokeOnCancellation { runCatching { currentSocket.get()?.close() } }
      Dispatchers.IO.dispatch(continuation.context) {
        continuation.resumeWith(
          runCatching {
            continuation.context.ensureActive()
            connect(addresses) { socket ->
                currentSocket.set(socket)
                continuation.context.ensureActive()
              }
              .use { socket -> requestStatus(socket, host) }
          },
        )
      }
    }

  private fun connect(addresses: List<InetAddress>, onSocket: (Socket) -> Unit): Socket {
    var failure: IOException? = null
    for (address in addresses) {
      val socket = Socket(Proxy.NO_PROXY)
      try {
        onSocket(socket)
        network.bindSocket(socket)
        socket.connect(InetSocketAddress(address, 443), 1_500)
        return socket
      } catch (error: IOException) {
        failure = error
      } finally {
        if (!socket.isConnected) socket.close()
      }
    }
    throw failure ?: IOException("No address available")
  }

  private fun requestStatus(socket: Socket, host: String): Int {
    // The isolated TLS connection has no browser cookies, client keys, HTTP authentication,
    // configured proxy, or redirect handling. Send only a HEAD request for the origin root.
    val tls = SSLContext.getInstance("TLS").apply { init(emptyArray<KeyManager>(), null, null) }
    val secure = tls.socketFactory.createSocket(socket, host, 443, true) as SSLSocket
    return secure.use {
      it.sslParameters = it.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
      it.startHandshake()
      it.getOutputStream().apply {
        write(
          "HEAD / HTTP/1.1\r\nHost: $host\r\nConnection: close\r\n\r\n"
            .toByteArray(Charsets.US_ASCII),
        )
        flush()
      }
      readStatus(it)
    }
  }

  private fun readStatus(socket: SSLSocket): Int {
    val input = socket.getInputStream().buffered()
    val line = StringBuilder()
    repeat(512) {
      val byte = input.read()
      if (byte == -1) throw IOException("Incomplete HTTP response")
      if (byte == '\n'.code) {
        return HTTP_STATUS.matchEntire(line.toString().removeSuffix("\r"))
          ?.groupValues
          ?.get(1)
          ?.toInt() ?: throw IOException("Invalid HTTP response")
      }
      line.append(byte.toChar())
    }
    throw IOException("HTTP status line too long")
  }

  private companion object {
    val HTTP_STATUS = Regex("HTTP/1\\.[01] ([1-5][0-9]{2})(?: .*)?")
  }
}
