package com.sakiyui.dormhome.ui.icons

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 按需精简图标集合：复用 material-icons-core 基础图标 + 轻量手写矢量图标，
 * 彻底移除庞大的 material-icons-extended 依赖（节省 10MB+ DEX 体积与类加载开销）。
 */
object DormIcons {

    // 直接复用 material-icons-core
    val ArrowBack: ImageVector get() = Icons.AutoMirrored.Rounded.ArrowBack
    val Add: ImageVector get() = Icons.Rounded.Add
    val Check: ImageVector get() = Icons.Rounded.Check
    val CheckCircle: ImageVector get() = Icons.Rounded.CheckCircle
    val Close: ImageVector get() = Icons.Rounded.Close
    val Home: ImageVector get() = Icons.Rounded.Home
    val Info: ImageVector get() = Icons.Rounded.Info
    val Lock: ImageVector get() = Icons.Rounded.Lock
    val Person: ImageVector get() = Icons.Rounded.Person
    val Refresh: ImageVector get() = Icons.Rounded.Refresh
    val Settings: ImageVector get() = Icons.Rounded.Settings
    val Warning: ImageVector get() = Icons.Rounded.Warning

    val WarningAmber: ImageVector get() = Icons.Rounded.Warning

    // 以下为轻量按需矢量图标（24dp 标准视口，lazy 缓存单例）

    val Remove: ImageVector by lazy {
        vector("Remove") {
            fill {
                moveTo(18f, 13f)
                horizontalLineTo(6f)
                curveToRelative(-0.55f, 0f, -1f, -0.45f, -1f, -1f)
                reflectiveCurveToRelative(0.45f, -1f, 1f, -1f)
                horizontalLineToRelative(12f)
                curveToRelative(0.55f, 0f, 1f, 0.45f, 1f, 1f)
                reflectiveCurveToRelative(-0.45f, 1f, -1f, 1f)
                close()
            }
        }
    }

    val ChevronRight: ImageVector by lazy {
        vector("ChevronRight") {
            stroke {
                moveTo(9.5f, 6.5f)
                lineTo(15f, 12f)
                lineTo(9.5f, 17.5f)
            }
        }
    }

    val UnfoldMore: ImageVector by lazy {
        vector("UnfoldMore") {
            stroke {
                moveTo(8f, 9f)
                lineTo(12f, 5f)
                lineTo(16f, 9f)
            }
            stroke {
                moveTo(8f, 15f)
                lineTo(12f, 19f)
                lineTo(16f, 15f)
            }
        }
    }

    val GridView: ImageVector by lazy {
        vector("GridView") {
            fill {
                roundRect(3f, 3f, 8f, 8f, 2f)
                roundRect(13f, 3f, 8f, 8f, 2f)
                roundRect(3f, 13f, 8f, 8f, 2f)
                roundRect(13f, 13f, 8f, 8f, 2f)
            }
        }
    }

    val Bolt: ImageVector by lazy {
        vector("Bolt") {
            fill {
                moveTo(13f, 2f)
                lineTo(5.5f, 13f)
                horizontalLineTo(11.5f)
                lineTo(10.5f, 22f)
                lineTo(18.5f, 11f)
                horizontalLineTo(12.5f)
                close()
            }
        }
    }

    val History: ImageVector by lazy {
        vector("History") {
            stroke {
                moveTo(4f, 12f)
                arcToRelative(8f, 8f, 0f, true, true, 2.34f, 5.66f)
                moveTo(4f, 7f)
                verticalLineTo(12f)
                horizontalLineTo(9f)
            }
            stroke {
                moveTo(12f, 7.5f)
                verticalLineTo(12.2f)
                lineTo(15.2f, 14f)
            }
        }
    }

    val AcUnit: ImageVector by lazy {
        vector("AcUnit") {
            stroke {
                moveTo(12f, 3f); verticalLineTo(21f)
                moveTo(3f, 12f); horizontalLineTo(21f)
                moveTo(5.6f, 5.6f); lineTo(18.4f, 18.4f)
                moveTo(18.4f, 5.6f); lineTo(5.6f, 18.4f)
                moveTo(9.5f, 4.5f); lineTo(12f, 7f); lineTo(14.5f, 4.5f)
                moveTo(9.5f, 19.5f); lineTo(12f, 17f); lineTo(14.5f, 19.5f)
            }
        }
    }

    val CreditCard: ImageVector by lazy {
        vector("CreditCard") {
            stroke {
                roundRect(3f, 5f, 18f, 14f, 2.5f)
                moveTo(3f, 10f); horizontalLineTo(21f)
                moveTo(7f, 15f); horizontalLineTo(11f)
            }
        }
    }

    val AutoAwesome: ImageVector by lazy {
        vector("AutoAwesome") {
            fill {
                moveTo(12f, 2f)
                lineTo(14.2f, 9.8f)
                lineTo(22f, 12f)
                lineTo(14.2f, 14.2f)
                lineTo(12f, 22f)
                lineTo(9.8f, 14.2f)
                lineTo(2f, 12f)
                lineTo(9.8f, 9.8f)
                close()
            }
        }
    }

    val DoorFront: ImageVector by lazy {
        vector("DoorFront") {
            stroke {
                moveTo(6f, 20f); verticalLineTo(5f)
                curveToRelative(0f, -1.1f, 0.9f, -2f, 2f, -2f)
                horizontalLineTo(16f)
                curveToRelative(1.1f, 0f, 2f, 0.9f, 2f, 2f)
                verticalLineTo(20f)
                moveTo(4f, 20f); horizontalLineTo(20f)
                moveTo(14.5f, 12f); horizontalLineTo(14.6f)
            }
        }
    }

    val LockOpen: ImageVector by lazy {
        vector("LockOpen") {
            stroke {
                roundRect(5f, 11f, 14f, 10f, 2.5f)
                moveTo(8f, 11f); verticalLineTo(7f)
                arcToRelative(4f, 4f, 0f, false, true, 7.6f, -1.7f)
                moveTo(12f, 15.5f); verticalLineTo(17.5f)
            }
        }
    }

    val SyncLock: ImageVector by lazy {
        vector("SyncLock") {
            stroke {
                moveTo(5f, 11f)
                arcToRelative(7f, 7f, 0f, false, true, 12.2f, -4.6f)
                moveTo(19f, 13f)
                arcToRelative(7f, 7f, 0f, false, true, -12.2f, 4.6f)
                moveTo(15.5f, 6.5f); horizontalLineTo(18f); verticalLineTo(4f)
                moveTo(8.5f, 17.5f); horizontalLineTo(6f); verticalLineTo(20f)
            }
            fill {
                roundRect(9.5f, 10.5f, 5f, 4f, 1f)
            }
        }
    }

    val BatteryFull: ImageVector by lazy {
        vector("BatteryFull") {
            stroke {
                roundRect(7f, 4.5f, 10f, 16.5f, 2f)
                moveTo(10f, 2.5f); horizontalLineTo(14f)
            }
            fill {
                roundRect(9.2f, 7f, 5.6f, 11.8f, 0.8f)
            }
        }
    }

    val Battery4Bar: ImageVector by lazy {
        vector("Battery4Bar") {
            stroke {
                roundRect(7f, 4.5f, 10f, 16.5f, 2f)
                moveTo(10f, 2.5f); horizontalLineTo(14f)
            }
            fill {
                roundRect(9.2f, 11.5f, 5.6f, 7.3f, 0.8f)
            }
        }
    }

    val BatteryAlert: ImageVector by lazy {
        vector("BatteryAlert") {
            stroke {
                roundRect(7f, 4.5f, 10f, 16.5f, 2f)
                moveTo(10f, 2.5f); horizontalLineTo(14f)
                moveTo(12f, 8.5f); verticalLineTo(13.5f)
                moveTo(12f, 16.8f); verticalLineTo(17.1f)
            }
        }
    }

    val PersonAddAlt1: ImageVector by lazy {
        vector("PersonAddAlt1") {
            stroke {
                circle(9.5f, 8f, 3.5f)
                moveTo(3.5f, 19.5f)
                curveToRelative(0f, -3.2f, 2.7f, -5.5f, 6f, -5.5f)
                reflectiveCurveToRelative(6f, 2.3f, 6f, 5.5f)
                moveTo(18f, 8f); verticalLineTo(14f)
                moveTo(15f, 11f); horizontalLineTo(21f)
            }
        }
    }

    val Key: ImageVector by lazy {
        vector("Key") {
            stroke {
                circle(7.5f, 12f, 3.8f)
                moveTo(11.3f, 12f); horizontalLineTo(20.5f)
                moveTo(17.5f, 12f); verticalLineTo(15f)
                moveTo(20.5f, 12f); verticalLineTo(14.5f)
            }
        }
    }

    val PhoneAndroid: ImageVector by lazy {
        vector("PhoneAndroid") {
            stroke {
                roundRect(6.5f, 2.5f, 11f, 19f, 2.2f)
                moveTo(10.5f, 18.2f); horizontalLineTo(13.5f)
            }
        }
    }

    val Sms: ImageVector by lazy {
        vector("Sms") {
            stroke {
                moveTo(4f, 6f)
                curveToRelative(0f, -1.1f, 0.9f, -2f, 2f, -2f)
                horizontalLineTo(18f)
                curveToRelative(1.1f, 0f, 2f, 0.9f, 2f, 2f)
                verticalLineTo(15f)
                curveToRelative(0f, 1.1f, -0.9f, 2f, -2f, 2f)
                horizontalLineTo(8.5f)
                lineTo(4f, 20.5f)
                close()
                moveTo(8.5f, 10.5f); horizontalLineTo(8.6f)
                moveTo(12f, 10.5f); horizontalLineTo(12.1f)
                moveTo(15.5f, 10.5f); horizontalLineTo(15.6f)
            }
        }
    }

    val Visibility: ImageVector by lazy {
        vector("Visibility") {
            stroke {
                moveTo(2.5f, 12f)
                curveToRelative(2.2f, -4.2f, 5.7f, -6.5f, 9.5f, -6.5f)
                reflectiveCurveToRelative(7.3f, 2.3f, 9.5f, 6.5f)
                curveToRelative(-2.2f, 4.2f, -5.7f, 6.5f, -9.5f, 6.5f)
                reflectiveCurveToRelative(-7.3f, -2.3f, -9.5f, -6.5f)
                close()
                circle(12f, 12f, 3f)
            }
        }
    }

    val VisibilityOff: ImageVector by lazy {
        vector("VisibilityOff") {
            stroke {
                moveTo(3f, 3f); lineTo(21f, 21f)
                moveTo(10.6f, 5.7f)
                curveToRelative(0.5f, -0.1f, 0.9f, -0.2f, 1.4f, -0.2f)
                curveToRelative(3.8f, 0f, 7.3f, 2.3f, 9.5f, 6.5f)
                curveToRelative(-0.8f, 1.5f, -1.8f, 2.8f, -3f, 3.8f)
                moveTo(6.3f, 7.4f)
                curveToRelative(-1.5f, 1.2f, -2.8f, 2.7f, -3.8f, 4.6f)
                curveToRelative(2.2f, 4.2f, 5.7f, 6.5f, 9.5f, 6.5f)
                curveToRelative(1.4f, 0f, 2.8f, -0.3f, 4.1f, -0.9f)
            }
        }
    }

    val Logout: ImageVector by lazy {
        vector("Logout") {
            stroke {
                moveTo(10f, 4f); horizontalLineTo(6f)
                curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
                verticalLineTo(18f)
                curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
                horizontalLineTo(10f)
                moveTo(15.5f, 8f); lineTo(20f, 12f); lineTo(15.5f, 16f)
                moveTo(20f, 12f); horizontalLineTo(9.5f)
            }
        }
    }

    val BrightnessAuto: ImageVector by lazy {
        vector("BrightnessAuto") {
            stroke {
                circle(12f, 12f, 8.5f)
                moveTo(9.2f, 15.5f); lineTo(12f, 8.5f); lineTo(14.8f, 15.5f)
                moveTo(10.2f, 13.5f); horizontalLineTo(13.8f)
            }
        }
    }

    val LightMode: ImageVector by lazy {
        vector("LightMode") {
            stroke {
                circle(12f, 12f, 4.2f)
                moveTo(12f, 2.5f); verticalLineTo(4.8f)
                moveTo(12f, 19.2f); verticalLineTo(21.5f)
                moveTo(2.5f, 12f); horizontalLineTo(4.8f)
                moveTo(19.2f, 12f); horizontalLineTo(21.5f)
                moveTo(5.3f, 5.3f); lineTo(6.9f, 6.9f)
                moveTo(17.1f, 17.1f); lineTo(18.7f, 18.7f)
                moveTo(18.7f, 5.3f); lineTo(17.1f, 6.9f)
                moveTo(6.9f, 17.1f); lineTo(5.3f, 18.7f)
            }
        }
    }

    val DarkMode: ImageVector by lazy {
        vector("DarkMode") {
            fill {
                moveTo(12.2f, 3.2f)
                arcToRelative(8.8f, 8.8f, 0f, true, false, 8.6f, 11.4f)
                arcToRelative(6.8f, 6.8f, 0f, false, true, -8.6f, -11.4f)
                close()
            }
        }
    }

    val DeleteOutline: ImageVector by lazy {
        vector("DeleteOutline") {
            stroke {
                moveTo(5f, 7f); horizontalLineTo(19f)
                moveTo(9f, 7f); verticalLineTo(4.8f)
                curveToRelative(0f, -0.7f, 0.6f, -1.3f, 1.3f, -1.3f)
                horizontalLineTo(13.7f)
                curveToRelative(0.7f, 0f, 1.3f, 0.6f, 1.3f, 1.3f)
                verticalLineTo(7f)
                moveTo(7f, 7f); lineTo(8f, 19f)
                curveToRelative(0.1f, 0.9f, 0.8f, 1.5f, 1.7f, 1.5f)
                horizontalLineTo(14.3f)
                curveToRelative(0.9f, 0f, 1.6f, -0.6f, 1.7f, -1.5f)
                lineTo(17f, 7f)
                moveTo(10.2f, 11f); verticalLineTo(16.5f)
                moveTo(13.8f, 11f); verticalLineTo(16.5f)
            }
        }
    }

    val Timer: ImageVector by lazy {
        vector("Timer") {
            stroke {
                circle(12f, 13.5f, 7.2f)
                moveTo(9.5f, 3f); horizontalLineTo(14.5f)
                moveTo(12f, 9.5f); verticalLineTo(13.5f); lineTo(14.8f, 15f)
                moveTo(17.5f, 6.5f); lineTo(19.2f, 8.2f)
            }
        }
    }

    val Apartment: ImageVector by lazy {
        vector("Apartment") {
            stroke {
                moveTo(4f, 20f); horizontalLineTo(20f)
                moveTo(6f, 20f); verticalLineTo(5f)
                curveToRelative(0f, -0.8f, 0.7f, -1.5f, 1.5f, -1.5f)
                horizontalLineTo(16.5f)
                curveToRelative(0.8f, 0f, 1.5f, 0.7f, 1.5f, 1.5f)
                verticalLineTo(20f)
                moveTo(9.5f, 8f); horizontalLineTo(10.5f)
                moveTo(13.5f, 8f); horizontalLineTo(14.5f)
                moveTo(9.5f, 12f); horizontalLineTo(10.5f)
                moveTo(13.5f, 12f); horizontalLineTo(14.5f)
                moveTo(10.5f, 20f); verticalLineTo(16.2f); horizontalLineTo(13.5f); verticalLineTo(20f)
            }
        }
    }

    val Contactless: ImageVector by lazy {
        vector("Contactless") {
            stroke {
                moveTo(8.5f, 9.2f)
                arcToRelative(5f, 5f, 0f, false, true, 0f, 5.6f)
                moveTo(12f, 7f)
                arcToRelative(8.5f, 8.5f, 0f, false, true, 0f, 10f)
                moveTo(15.5f, 4.8f)
                arcToRelative(12f, 12f, 0f, false, true, 0f, 14.4f)
            }
        }
    }

    val School: ImageVector by lazy {
        vector("School") {
            stroke {
                moveTo(2.5f, 9.5f); lineTo(12f, 4.5f); lineTo(21.5f, 9.5f); lineTo(12f, 14.5f); close()
                moveTo(6f, 11.5f); verticalLineTo(16.5f)
                curveToRelative(0f, 1.5f, 2.7f, 2.8f, 6f, 2.8f)
                reflectiveCurveToRelative(6f, -1.3f, 6f, -2.8f)
                verticalLineTo(11.5f)
                moveTo(21f, 10f); verticalLineTo(15.5f)
            }
        }
    }

    val Speed: ImageVector by lazy {
        vector("Speed") {
            stroke {
                moveTo(4.2f, 17f)
                arcToRelative(8.5f, 8.5f, 0f, true, true, 15.6f, 0f)
                moveTo(12f, 14f); lineTo(16.2f, 9.8f)
                circle(12f, 14.5f, 1.3f)
            }
        }
    }

    val Tune: ImageVector by lazy {
        vector("Tune") {
            stroke {
                moveTo(4f, 7f); horizontalLineTo(20f)
                moveTo(4f, 12f); horizontalLineTo(20f)
                moveTo(4f, 17f); horizontalLineTo(20f)
                circle(9f, 7f, 1.6f)
                circle(15f, 12f, 1.6f)
                circle(10f, 17f, 1.6f)
            }
        }
    }

    val WaterDrop: ImageVector by lazy {
        vector("WaterDrop") {
            fill {
                moveTo(12f, 2.8f)
                curveToRelative(0f, 0f, -6.5f, 7.2f, -6.5f, 11.5f)
                arcToRelative(6.5f, 6.5f, 0f, false, false, 13f, 0f)
                curveToRelative(0f, -4.3f, -6.5f, -11.5f, -6.5f, -11.5f)
                close()
            }
        }
    }

    // MARK: - 内部构图辅助

    private fun vector(
        name: String,
        block: ImageVector.Builder.() -> Unit
    ): ImageVector = ImageVector.Builder(
        name = "DormIcons.$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply(block).build()

    private fun ImageVector.Builder.fill(block: PathBuilder.() -> Unit) {
        path(
            fill = SolidColor(Color.Black),
            pathFillType = PathFillType.NonZero,
            pathBuilder = block
        )
    }

    private fun ImageVector.Builder.stroke(
        width: Float = 2f,
        block: PathBuilder.() -> Unit
    ) {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block
        )
    }

    private fun PathBuilder.roundRect(x: Float, y: Float, w: Float, h: Float, r: Float) {
        moveTo(x + r, y)
        horizontalLineTo(x + w - r)
        arcToRelative(r, r, 0f, false, true, r, r)
        verticalLineTo(y + h - r)
        arcToRelative(r, r, 0f, false, true, -r, r)
        horizontalLineTo(x + r)
        arcToRelative(r, r, 0f, false, true, -r, -r)
        verticalLineTo(y + r)
        arcToRelative(r, r, 0f, false, true, r, -r)
        close()
    }

    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx - r, cy)
        arcToRelative(r, r, 0f, true, false, 2f * r, 0f)
        arcToRelative(r, r, 0f, true, false, -2f * r, 0f)
        close()
    }
}
