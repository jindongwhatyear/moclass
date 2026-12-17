package com.moning.kebiao.ui

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.moning.kebiao.ui.course.CourseEditScreen
import com.moning.kebiao.ui.importer.ImportScreen
import com.moning.kebiao.ui.importer.TemplateListScreen
import com.moning.kebiao.ui.semester.PeriodTimesScreen
import com.moning.kebiao.ui.semester.SemesterScreen
import com.moning.kebiao.ui.settings.HolidayScreen
import com.moning.kebiao.ui.settings.ReminderHealthScreen
import com.moning.kebiao.ui.settings.SettingsScreen
import com.moning.kebiao.ui.week.WeekScreen
import com.moning.kebiao.ui.week.WeekViewModel

object Routes {
    const val WEEK = "week"
    const val SETTINGS = "settings"
    const val SEMESTERS = "semesters"
    const val PERIODS = "periods"
    const val IMPORT = "import"
    const val TEMPLATES = "templates"
    const val HEALTH = "reminder-health"
    const val HOLIDAY = "holiday"
    const val EDIT = "edit?semesterId={semesterId}&courseId={courseId}&day={day}&unit={unit}"

    fun edit(semesterId: Long = 0, courseId: Long = 0, day: Int = 1, unit: Int = 1) =
        "edit?semesterId=$semesterId&courseId=$courseId&day=$day&unit=$unit"
}

@Composable
fun AppNav(nav: NavHostController = rememberNavController()) {
    NavHost(navController = nav, startDestination = Routes.WEEK) {
        composable(Routes.WEEK) {
            WeekScreen(
                onOpenSettings = { nav.navigate(Routes.SETTINGS) },
                onOpenHoliday = { nav.navigate(Routes.HOLIDAY) },
                onEditCourse = { id -> nav.navigate(Routes.edit(courseId = id)) },
                onAddCourse = { day, unit -> nav.navigate(Routes.edit(day = day, unit = unit)) },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                onBack = { nav.popBackStack() },
                onOpenSemesters = { nav.navigate(Routes.SEMESTERS) },
                onOpenPeriods = { nav.navigate(Routes.PERIODS) },
                onOpenImport = { nav.navigate(Routes.IMPORT) },
                onOpenTemplates = { nav.navigate(Routes.TEMPLATES) },
                onOpenHealth = { nav.navigate(Routes.HEALTH) },
            )
        }
        composable(Routes.HOLIDAY) {
            HolidayScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.HEALTH) {
            ReminderHealthScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.IMPORT) {
            ImportScreen(
                onBack = { nav.popBackStack() },
                onOpenTemplates = { nav.navigate(Routes.TEMPLATES) },
            )
        }
        composable(Routes.TEMPLATES) {
            TemplateListScreen(
                onBack = { nav.popBackStack() },
                onOpenImport = { nav.navigate(Routes.IMPORT) },
            )
        }
        composable(Routes.SEMESTERS) {
            SemesterScreen(
                onBack = { nav.popBackStack() },
                onOpenPeriods = { nav.navigate(Routes.PERIODS) },
                onOpenImport = { nav.navigate(Routes.IMPORT) },
                onOpenTemplates = { nav.navigate(Routes.TEMPLATES) },
            )
        }
        composable(Routes.PERIODS) {
            PeriodTimesScreen(onBack = { nav.popBackStack() })
        }
        composable(
            Routes.EDIT,
            arguments = listOf(
                navArgument("semesterId") { type = NavType.StringType; defaultValue = "0" },
                navArgument("courseId") { type = NavType.StringType; defaultValue = "0" },
                navArgument("day") { type = NavType.StringType; defaultValue = "1" },
                navArgument("unit") { type = NavType.StringType; defaultValue = "1" },
            ),
        ) { entry ->
            val args = entry.arguments
            CourseEditScreen(
                semesterId = args?.getString("semesterId")?.toLongOrNull() ?: 0L,
                courseId = args?.getString("courseId")?.toLongOrNull() ?: 0L,
                presetDay = args?.getString("day")?.toIntOrNull() ?: 1,
                presetUnit = args?.getString("unit")?.toIntOrNull() ?: 1,
                onBack = { nav.popBackStack() },
            )
        }
    }
}

@Composable
inline fun <reified VM : ViewModel> appViewModel(crossinline create: () -> VM): VM =
    viewModel(factory = viewModelFactory { initializer { create() } })
