package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.AnkiCardEntity
import com.example.data.local.VignetteAttemptEntity
import com.example.data.local.VignetteEntity
import com.example.data.model.ExamTrack
import com.example.data.model.HubResourceItem
import com.example.data.model.ResourceCategory
import com.example.data.model.ResourceHubCatalog
import com.example.data.model.StudyPlannerState
import com.example.data.model.SubjectTrack
import com.example.ui.theme.SlateNavy
import com.example.ui.util.ExternalLinkOpener

internal data class SubjectMasteryCount(
    val vignetteCount: Int,
    val solvedCount: Int,
    val remainingCount: Int,
    val progress: Float
)

internal data class HomePortalCategoryData(
    val category: ResourceCategory,
    val key: String,
    val categoryTestTag: String,
    val toggleTestTag: String,
    val seeAllTestTag: String,
    val collapseDescription: String,
    val expandDescription: String,
    val items: List<HubResourceItem>,
    val rows: List<List<HubResourceItem>>
)

private data class TodaysPlanText(
    val taskLine: String,
    val countdownText: String
)

internal fun subjectMasteryCounts(
    vignettes: List<VignetteEntity>,
    attemptsById: Map<String, VignetteAttemptEntity>
): Map<String, SubjectMasteryCount> {
    val totalBySubject = HashMap<String, Int>(SubjectTrack.entries.size)
    val solvedBySubject = HashMap<String, Int>(SubjectTrack.entries.size)
    val remainingBySubject = HashMap<String, Int>(SubjectTrack.entries.size)

    for (vignette in vignettes) {
        val subjectId = vignette.subjectTrackId
        totalBySubject[subjectId] = (totalBySubject[subjectId] ?: 0) + 1
        val attempt = attemptsById[vignette.id]
        if (attempt == null) {
            remainingBySubject[subjectId] = (remainingBySubject[subjectId] ?: 0) + 1
        } else if (attempt.isCorrect) {
            solvedBySubject[subjectId] = (solvedBySubject[subjectId] ?: 0) + 1
        }
    }

    return SubjectTrack.entries.associate { subject ->
        val total = totalBySubject[subject.id] ?: 0
        val solved = solvedBySubject[subject.id] ?: 0
        val remaining = remainingBySubject[subject.id] ?: 0
        val progress = if (total == 0) 0f else solved.toFloat() / total
        subject.id to SubjectMasteryCount(
            vignetteCount = total,
            solvedCount = solved,
            remainingCount = remaining,
            progress = progress
        )
    }
}

internal fun buildHomePortalCategories(
    categories: List<ResourceCategory> = ResourceHubCatalog.homeCategories,
    items: List<HubResourceItem> = ResourceHubCatalog.items
): List<HomePortalCategoryData> {
    val itemsByCategory = items.groupBy { it.category }
    return categories.map { category ->
        val categoryItems = itemsByCategory[category].orEmpty().take(4)
        val lowerName = category.name.lowercase()
        HomePortalCategoryData(
            category = category,
            key = "portal_category_${category.name}",
            categoryTestTag = "home_portal_category_$lowerName",
            toggleTestTag = "home_portal_toggle_$lowerName",
            seeAllTestTag = "home_portal_see_all_$lowerName",
            collapseDescription = "Collapse ${category.label}",
            expandDescription = "Expand ${category.label}",
            items = categoryItems,
            rows = categoryItems.chunked(2)
        )
    }
}

private val HOME_PORTAL_CATEGORIES: List<HomePortalCategoryData> = buildHomePortalCategories()

private val EXAM_TRACK_TEST_TAGS: Map<ExamTrack, String> =
    ExamTrack.entries.associateWith { track -> "exam_chip_${track.name.lowercase()}" }

@Composable
fun CommandHubScreen(
    selectedExamTrack: ExamTrack,
    plannerState: StudyPlannerState,
    vignettes: List<VignetteEntity>,
    attempts: List<VignetteAttemptEntity>,
    ankiCards: List<AnkiCardEntity>,
    onSelectExamTrack: (ExamTrack) -> Unit,
    onOpenSubjectQBank: (SubjectTrack) -> Unit,
    onNavigateTutor: () -> Unit,
    onNavigatePlanner: () -> Unit,
    onNavigateSearch: () -> Unit = {},
    onSeeAllResources: (ResourceCategory) -> Unit = {},
    onNavigateCalculators: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val attemptsById = remember(attempts) { attempts.associateBy { it.vignetteId } }
    val expandedCategories = remember {
        mutableStateMapOf<ResourceCategory, Boolean>().apply {
            HOME_PORTAL_CATEGORIES.forEach { put(it.category, true) }
        }
    }

    val subjectCounts = remember(vignettes, attemptsById) {
        subjectMasteryCounts(vignettes, attemptsById)
    }
    val subjectRows = remember { SubjectTrack.entries.chunked(2) }
    val dueAnkiBySubject = remember(ankiCards) {
        ankiCards
            .filter { !it.isMastered }
            .groupingBy { it.subjectTrackId }
            .eachCount()
    }
    val nextPlannerTask = remember(plannerState, subjectCounts, dueAnkiBySubject) {
        val remainingBySubject = subjectCounts.mapValues { it.value.remainingCount }
        plannerState.computeNextTask(
            subjectRemainingQuestions = remainingBySubject,
            subjectDueAnkiCards = dueAnkiBySubject
        )
    }
    val todaysPlanText = remember(nextPlannerTask) {
        nextPlannerTask?.let { task ->
            val prefix = if (task.isToday) {
                "Next today"
            } else {
                "Next (${task.slot.fullLabel})"
            }
            val countdownText = when {
                task.daysUntilExam > 1L -> "${task.daysUntilExam} days remaining"
                task.daysUntilExam == 1L -> "1 day remaining"
                task.daysUntilExam == 0L -> "Exam day is today"
                else -> "Exam date passed (${-task.daysUntilExam}d ago)"
            }
            TodaysPlanText(
                taskLine = "$prefix: ${task.subject.displayName} · ${task.questionsGoal} Qs · ${task.ankiCardsGoal} Anki cards",
                countdownText = countdownText
            )
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
                .testTag("command_hub_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // a. Header with app name and exam track selector
            item(key = "header") {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = SlateNavy),
                    elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_header_card")
                ) {
                    Column {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(132.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_clinical_hero_1796428108157),
                                contentDescription = stringResource(id = R.string.cd_hero_banner),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                SlateNavy.copy(alpha = 0.25f),
                                                SlateNavy.copy(alpha = 0.94f)
                                            )
                                        )
                                    )
                            )
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = stringResource(id = R.string.app_name),
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Text(
                                    text = "ATLS 11th · Harrison's 21st · Ethiopian STG",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFCBD5E1)
                                )
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Exam Calibration Track",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color(0xFFCBD5E1)
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ExamTrack.entries.forEach { track ->
                                    val selected = track == selectedExamTrack
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onSelectExamTrack(track) },
                                        label = { Text(track.label) },
                                        leadingIcon = if (selected) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Default.CheckCircle,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        } else null,
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                            labelColor = Color.White,
                                            containerColor = Color.White.copy(alpha = 0.08f)
                                        ),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag(EXAM_TRACK_TEST_TAGS.getValue(track))
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // b. Existing Search bar
            item(key = "search") {
                Card(
                    onClick = onNavigateSearch,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("dash_search_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = stringResource(id = R.string.cd_search),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(id = R.string.search_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "Search QBank, notes, library pages, Anki cards & Tutor",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }

            // c. Today's plan
            item(key = "today_plan") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dash_todays_plan_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CalendarMonth,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = stringResource(id = R.string.home_todays_plan_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            if (nextPlannerTask != null) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(50.dp)
                                ) {
                                    Text(
                                        text = plannerState.examTarget.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        if (todaysPlanText == null) {
                            Text(
                                text = stringResource(id = R.string.home_set_exam_date),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("dash_todays_plan_empty_text")
                            )
                        } else {
                            Text(
                                text = todaysPlanText.taskLine,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.testTag("dash_todays_plan_task_text")
                            )
                            Text(
                                text = todaysPlanText.countdownText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            OutlinedButton(
                                onClick = onNavigatePlanner,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("dash_open_planner_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CalendarMonth,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(id = R.string.home_open_planner))
                            }
                        }
                    }
                }
            }

            // d. Existing 10 Subject Mastery grid
            item(key = "subject_mastery") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Subject Mastery",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "Equal Depth",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    subjectRows.forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            pair.forEach { subject ->
                                val counts = subjectCounts.getValue(subject.id)
                                SubjectMasteryTile(
                                    subject = subject,
                                    vignetteCount = counts.vignetteCount,
                                    solvedCount = counts.solvedCount,
                                    progress = counts.progress,
                                    onClick = { onOpenSubjectQBank(subject) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (pair.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // e. Socratic AI Tutor shortcut
            item(key = "tutor_shortcut") {
                ElevatedCard(
                    onClick = onNavigateTutor,
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dash_socratic_tutor_card")
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Psychology,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "OnCourse Socratic AI Tutor",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "Asks \"What is the next best step?\" · Search Grounding + High-Thinking mode",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // e2. Clinical Calculators shortcut
            item(key = "calculators_shortcut") {
                ElevatedCard(
                    onClick = onNavigateCalculators,
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dash_calculators_card")
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Calculate,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondary
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(id = R.string.nav_calculators),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = stringResource(id = R.string.calculators_card_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // f. External Research & Guideline Portals section (6 collapsible categories)
            item(key = "portals_heading") {
                Text(
                    text = "External Research & Guideline Portals",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.testTag("home_portals_heading")
                )
            }

            HOME_PORTAL_CATEGORIES.forEach { portalCategory ->
                val category = portalCategory.category
                val isExpanded = expandedCategories[category] ?: true
                item(key = portalCategory.key) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(portalCategory.categoryTestTag)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { expandedCategories[category] = !isExpanded }
                                    .minimumInteractiveComponentSize()
                                    .padding(vertical = 4.dp, horizontal = 2.dp)
                                    .testTag(portalCategory.toggleTestTag),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = if (isExpanded) portalCategory.collapseDescription else portalCategory.expandDescription,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = category.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(
                                onClick = { onSeeAllResources(category) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag(portalCategory.seeAllTestTag)
                            ) {
                                Text(stringResource(id = R.string.portal_see_all))
                            }
                        }

                        AnimatedVisibility(visible = isExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                portalCategory.rows.forEach { rowItems ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        rowItems.forEach { link ->
                                            HomePortalLinkCard(
                                                item = link,
                                                onClick = { ExternalLinkOpener.open(context, link.url) },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        if (rowItems.size == 1) Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomePortalLinkCard(
    item: HubResourceItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardTestTag = remember(item.id) { "external_link_${item.id}" }
    val openContentDescription = remember(item.title) { "Open ${item.title}" }
    val loginBadgeTag = remember(item.id) { "link_badge_login_${item.id}" }
    val googleBadgeTag = remember(item.id) { "link_badge_google_${item.id}" }
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .testTag(cardTestTag)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = openContentDescription,
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .size(15.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = item.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (item.requiresLogin || item.usesGoogleSignIn) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (item.requiresLogin) {
                        PortalBadgePill(
                            text = stringResource(id = R.string.portal_requires_login),
                            showLock = true,
                            testTag = loginBadgeTag
                        )
                    }
                    if (item.usesGoogleSignIn) {
                        PortalBadgePill(
                            text = stringResource(id = R.string.portal_google_sign_in),
                            showLock = false,
                            testTag = googleBadgeTag
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PortalBadgePill(
    text: String,
    showLock: Boolean,
    testTag: String
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(4.dp)
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = 5.dp, vertical = 2.dp)
                .testTag(testTag),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (showLock) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(10.dp),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun SubjectMasteryTile(
    subject: SubjectTrack,
    vignetteCount: Int,
    solvedCount: Int,
    progress: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tileTestTag = remember(subject.id) { "subject_tile_${subject.id}" }
    val masteredLabel = remember(solvedCount, vignetteCount) { "$solvedCount/$vignetteCount mastered" }
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .testTag(tileTestTag)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = subject.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Default.School,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = subject.primaryGuideline,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(4.dp))
            )
            Text(
                text = masteredLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
