package com.neonyne.lasthavenlauncher

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics

@Composable
internal fun AddonRuntimeNotice() {
  Text(
    stringResource(R.string.addon_runtime_inactive),
    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    color = MaterialTheme.colorScheme.tertiary,
    style = MaterialTheme.typography.bodySmall,
  )
}
