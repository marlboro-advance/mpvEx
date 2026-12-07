// SPDX-License-Identifier: AGPL-3.0-or-later
package app.gyrolet.mpvrx.ui.browser.states

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.presentation.components.AppAlertDialog
import app.gyrolet.mpvrx.presentation.components.AppDialogTextButton
import app.gyrolet.mpvrx.ui.components.AppToast
import app.gyrolet.mpvrx.ui.icons.AppIcon
import app.gyrolet.mpvrx.ui.icons.Icon
import app.gyrolet.mpvrx.ui.icons.Icons
import app.gyrolet.mpvrx.ui.player.controls.components.rememberTvInitialFocusRequester
import app.gyrolet.mpvrx.ui.player.controls.components.tvFocusHighlight
import app.gyrolet.mpvrx.ui.player.controls.components.tvInitialFocus
import app.gyrolet.mpvrx.ui.theme.AppConnectedShapeTokens
import app.gyrolet.mpvrx.ui.theme.ConnectedLayout
import app.gyrolet.mpvrx.ui.theme.rememberConnectedShape

@Composable
internal fun PlayStoreWelcomeDialog(onDismiss: () -> Unit) {
  val context = LocalContext.current
  val colors = MaterialTheme.colorScheme
  val githubUrl = stringResource(R.string.github_repo_url)
  val telegramUrl = stringResource(R.string.telegram_group_url)
  val continueFocus = rememberTvInitialFocusRequester()

  fun openLink(url: String) {
    try {
      context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (_: ActivityNotFoundException) {
      AppToast.warning(context, context.getString(R.string.no_app_for_action))
    }
  }

  AppAlertDialog(
    onDismissRequest = onDismiss,
    icon = {
      Surface(
        shape = MaterialTheme.shapes.medium,
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
      ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
          Icon(Icons.RoundedFilled.AutoAwesome, contentDescription = null, modifier = Modifier.size(24.dp))
        }
      }
    },
    title = { Text(stringResource(R.string.play_store_welcome_title)) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        Text(
          text = stringResource(R.string.play_store_welcome_intro),
          style = MaterialTheme.typography.bodyMedium,
        )
        Column(verticalArrangement = Arrangement.spacedBy(AppConnectedShapeTokens.spacing)) {
          WelcomeLink(
            title = stringResource(R.string.play_store_welcome_github_title),
            description = stringResource(R.string.play_store_welcome_github_description),
            icon = AppIcon(R.drawable.ic_github),
            shape = rememberConnectedShape(0, 2, ConnectedLayout.Vertical),
            containerColor = colors.primaryContainer,
            contentColor = colors.onPrimaryContainer,
            onClick = { openLink(githubUrl) },
          )
          WelcomeLink(
            title = stringResource(R.string.play_store_welcome_telegram_title),
            description = stringResource(R.string.play_store_welcome_telegram_description),
            icon = Icons.RoundedFilled.Person,
            shape = rememberConnectedShape(1, 2, ConnectedLayout.Vertical),
            containerColor = colors.tertiaryContainer,
            contentColor = colors.onTertiaryContainer,
            onClick = { openLink(telegramUrl) },
          )
        }
      }
    },
    confirmButton = {
      AppDialogTextButton(
        onClick = onDismiss,
        modifier = Modifier.fillMaxWidth().tvInitialFocus(continueFocus),
      ) {
        Text(stringResource(R.string.play_store_welcome_continue))
      }
    },
  )
}

@Composable
private fun WelcomeLink(
  title: String,
  description: String,
  icon: AppIcon,
  shape: Shape,
  containerColor: Color,
  contentColor: Color,
  onClick: () -> Unit,
) {
  Surface(
    onClick = onClick,
    modifier = Modifier.fillMaxWidth().tvFocusHighlight(shape, clipToShape = false),
    shape = shape,
    color = containerColor,
    contentColor = contentColor,
  ) {
    Row(
      modifier = Modifier.padding(16.dp),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
        Text(description, style = MaterialTheme.typography.bodySmall)
      }
      Icon(Icons.RoundedFilled.Link, contentDescription = null, modifier = Modifier.size(18.dp))
    }
  }
}
