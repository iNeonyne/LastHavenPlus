package com.neonyne.lasthavenlauncher

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource

@Composable
internal fun ConnectionFailureActions(onCheckConnection: () -> Unit) {
  val context = LocalContext.current
  if (remember(context) { hasNoInternetNetwork(context) }) {
    Text(stringResource(R.string.connection_no_network), color = DesignTokens.textSecondary)
  }
  OutlinedButton(onClick = onCheckConnection) {
    Text(stringResource(R.string.action_check_connection))
  }
}

@Composable
internal fun ConnectionCheck.dnsText(): String =
  stringResource(
    when (dns) {
      DnsCheck.INVALID_URL -> R.string.connection_invalid_url
      DnsCheck.NO_NETWORK -> R.string.connection_no_network
      DnsCheck.PASSED -> R.string.connection_dns_passed
      DnsCheck.FAILED -> R.string.connection_dns_failed
      DnsCheck.TIMEOUT -> R.string.connection_timeout
      DnsCheck.UNAVAILABLE -> R.string.connection_unavailable
    },
  )

@Composable
internal fun ConnectionCheck.httpsText(): String =
  when (https) {
    HttpsCheck.SKIPPED -> stringResource(R.string.connection_skipped)
    HttpsCheck.PASSED ->
      stringResource(R.string.connection_https_passed, httpStatus ?: 0, responseMillis ?: 0L)
    HttpsCheck.HTTP_ERROR ->
      stringResource(R.string.connection_http_error, httpStatus ?: 0, responseMillis ?: 0L)
    HttpsCheck.TLS_ERROR -> stringResource(R.string.connection_tls_error)
    HttpsCheck.TIMEOUT -> stringResource(R.string.connection_timeout)
    HttpsCheck.UNAVAILABLE -> stringResource(R.string.connection_https_unavailable)
  }
