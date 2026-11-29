package ua.rytm.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import org.junit.Rule
import org.junit.Test
import ua.rytm.app.data.ProfileAppearance
import ua.rytm.app.ui.screens.ProfileAvatar
import ua.rytm.app.ui.theme.RytmTheme

class ProfileAvatarAccessibilityTest {
    @get:Rule val compose = createComposeRule()

    @Test fun allAvatarVariantsExposeTheActionLabel() {
        val photo = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a97sAAAAASUVORK5CYII="
        val cases = listOf(
            Triple(ProfileAppearance(), "", "Empty profile"),
            Triple(ProfileAppearance(), "Max", "Initial profile"),
            Triple(ProfileAppearance(avatar = "builtin:fox"), "", "Icon profile"),
            Triple(ProfileAppearance(avatar = photo), "", "Photo profile"),
        )
        compose.setContent {
            RytmTheme {
                Column {
                    for ((profile, fallback, description) in cases) {
                        ProfileAvatar(profile, fallback, description, Modifier.clickable {})
                    }
                }
            }
        }
        for ((_, _, description) in cases) {
            compose.onNodeWithContentDescription(description).assertHasClickAction()
        }
    }
}
