package com.example.ui.editor

import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.NotesViewModel
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    viewModel: NotesViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activeNote by viewModel.selectedNote.collectAsState()
    val noteContent by viewModel.noteContentState.collectAsState()
    val editorFontSize by viewModel.editorFontSize.collectAsState()
    val showLineNumbers by viewModel.showLineNumbers.collectAsState()
    val wordWrapEnabled by viewModel.wordWrapEnabled.collectAsState()
    val canUndoContent by viewModel.canUndoContent.collectAsState()
    val canRedoContent by viewModel.canRedoContent.collectAsState()
    val uploadBannerEvent by viewModel.googleDriveUploadBanner.collectAsState(initial = "")
    val horizontalScrollState = rememberScrollState()
    val editorFocusRequester = remember { FocusRequester() }

    var noteTitle by remember(activeNote?.id) { mutableStateOf(activeNote?.title.orEmpty()) }
    var currentFieldValue by remember(activeNote?.id) { mutableStateOf(TextFieldValue(noteContent)) }
    val currentTextState = currentFieldValue.text
    var originalTitle by remember(activeNote?.id) { mutableStateOf(activeNote?.title.orEmpty()) }
    var originalContent by remember(activeNote?.id) { mutableStateOf(noteContent) }

    var isSearchBarVisible by remember { mutableStateOf(false) }
    var editorSearchQuery by remember { mutableStateOf("") }
    var showEditorMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameDraft by remember { mutableStateOf("") }
    var showUnsavedDialog by remember { mutableStateOf(false) }

    // Sync Banner state
    var showSyncBanner by remember { mutableStateOf(false) }
    var bannerNoteTitle by remember { mutableStateOf("") }

    // Capture background Google Drive upload events to trigger sliding banner notification
    LaunchedEffect(uploadBannerEvent) {
        if (uploadBannerEvent.isNotBlank()) {
            bannerNoteTitle = uploadBannerEvent
            showSyncBanner = true
            delay(4000) // Display banner for 4 seconds
            showSyncBanner = false
        }
    }

    val hasUnsavedChanges = noteTitle != originalTitle || currentTextState != originalContent

    LaunchedEffect(wordWrapEnabled) {
        if (wordWrapEnabled) horizontalScrollState.scrollTo(0)
    }

    fun saveNote(leaveAfterSave: Boolean) {
        val titleToSave = noteTitle.trim()
        val contentToSave = currentTextState
        if (titleToSave.isEmpty()) {
            Toast.makeText(context, "Please enter a valid title", Toast.LENGTH_SHORT).show()
            return
        }

        viewModel.saveActiveNote(titleToSave, contentToSave) { success ->
            if (success) {
                originalTitle = titleToSave
                originalContent = contentToSave
                showUnsavedDialog = false
                if (leaveAfterSave) onNavigateBack()
            }
        }
    }

    fun requestBack() {
        if (hasUnsavedChanges) {
            showUnsavedDialog = true
        } else {
            onNavigateBack()
        }
    }

    BackHandler(onBack = ::requestBack)

    fun moveCursor(direction: CursorDirection) {
        val text = currentFieldValue.text
        val selection = currentFieldValue.selection
        val cursor = selection.end.coerceIn(0, text.length)
        val target = when (direction) {
            CursorDirection.Left -> if (selection.collapsed) (cursor - 1).coerceAtLeast(0) else selection.min
            CursorDirection.Right -> if (selection.collapsed) (cursor + 1).coerceAtMost(text.length) else selection.max
            CursorDirection.Up -> moveCursorToAdjacentLine(text, cursor, moveUp = true)
            CursorDirection.Down -> moveCursorToAdjacentLine(text, cursor, moveUp = false)
        }
        editorFocusRequester.requestFocus()
        currentFieldValue = currentFieldValue.copy(selection = TextRange(target))
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = noteTitle.ifBlank { if (activeNote != null) "Untitled" else "New Note" },
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = ::requestBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Go back to Notes Index"
                        )
                    }
                },
                actions = {
                    // Search term identifier
                    IconButton(
                        onClick = {
                            isSearchBarVisible = !isSearchBarVisible
                            if (!isSearchBarVisible) {
                                editorSearchQuery = ""
                            }
                        }
                    ) {
                        Icon(
                            imageVector = if (isSearchBarVisible) Icons.Default.Close else Icons.Default.Search,
                            contentDescription = "Search inside body"
                        )
                    }

                    // Save note action
                    Button(
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = Color.White
                        ),
                        onClick = {
                            saveNote(leaveAfterSave = false)
                        },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Icon(imageVector = Icons.Default.Save, contentDescription = "Save file", modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }

                    Box {
                        IconButton(onClick = { showEditorMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Editor options")
                        }
                        DropdownMenu(
                            expanded = showEditorMenu,
                            onDismissRequest = { showEditorMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Rename") },
                                onClick = {
                                    renameDraft = noteTitle
                                    showEditorMenu = false
                                    showRenameDialog = true
                                }
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Undo") },
                                onClick = {
                                    viewModel.undoNoteContent()?.let {
                                        currentFieldValue = TextFieldValue(it, TextRange(it.length))
                                    }
                                },
                                enabled = canUndoContent
                            )
                            DropdownMenuItem(
                                text = { Text("Redo") },
                                onClick = {
                                    viewModel.redoNoteContent()?.let {
                                        currentFieldValue = TextFieldValue(it, TextRange(it.length))
                                    }
                                },
                                enabled = canRedoContent
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Decrease text size") },
                                onClick = { viewModel.adjustEditorFontSize(-2f) },
                                enabled = editorFontSize > 12f
                            )
                            DropdownMenuItem(
                                text = { Text("Text size: ${editorFontSize.toInt()} sp") },
                                onClick = {},
                                enabled = false
                            )
                            DropdownMenuItem(
                                text = { Text("Increase text size") },
                                onClick = { viewModel.adjustEditorFontSize(2f) },
                                enabled = editorFontSize < 32f
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Line numbers") },
                                trailingIcon = {
                                    Switch(
                                        checked = showLineNumbers,
                                        onCheckedChange = viewModel::setShowLineNumbers
                                    )
                                },
                                onClick = {
                                    viewModel.setShowLineNumbers(!showLineNumbers)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Word wrap") },
                                trailingIcon = {
                                    Switch(
                                        checked = wordWrapEnabled,
                                        onCheckedChange = viewModel::setWordWrapEnabled
                                    )
                                },
                                onClick = {
                                    viewModel.setWordWrapEnabled(!wordWrapEnabled)
                                }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
        modifier = modifier
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(innerPadding)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp)
            ) {
                // Sliding search drawer
                AnimatedVisibility(
                    visible = isSearchBarVisible,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Icon(imageVector = Icons.Default.Search, contentDescription = "Active search", tint = Color(0xFF64748B), modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(12.dp))
                            OutlinedTextField(
                                value = editorSearchQuery,
                                onValueChange = { editorSearchQuery = it },
                                placeholder = { Text("Find text in document...", fontSize = 13.sp, color = Color(0xFF64748B)) },
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color.Transparent,
                                    unfocusedBorderColor = Color.Transparent,
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    focusedTextColor = MaterialTheme.colorScheme.onBackground,
                                    unfocusedTextColor = MaterialTheme.colorScheme.onBackground
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            if (editorSearchQuery.isNotEmpty()) {
                                IconButton(onClick = { editorSearchQuery = "" }) {
                                    Icon(imageVector = Icons.Default.Close, contentDescription = "Clear field", tint = Color(0xFF64748B), modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }

                // Smooth Text area
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .then(
                            if (wordWrapEnabled) Modifier
                            else Modifier.horizontalScroll(horizontalScrollState)
                        )
                ) {
                    OutlinedTextField(
                        value = currentFieldValue,
                        onValueChange = { fieldValue ->
                            currentFieldValue = fieldValue
                            viewModel.updateNoteContent(fieldValue.text)
                        },
                        placeholder = { Text("Start drafting secure notes...", style = TextStyle(fontSize = editorFontSize.sp)) },
                        textStyle = TextStyle(
                            fontSize = editorFontSize.sp,
                            lineHeight = (editorFontSize * 1.5f).sp,
                            color = MaterialTheme.colorScheme.onBackground
                        ),
                        visualTransformation = SearchHighlightResultTransformation(
                            query = editorSearchQuery,
                            showLineNumbers = showLineNumbers,
                            lineNumberColor = MaterialTheme.colorScheme.primary,
                            lineNumberBackground = MaterialTheme.colorScheme.secondary,
                            lineNumberFontSizeSp = editorFontSize,
                            highlightColor = Color(0xFFFACC15),
                            textColor = Color(0xFF1E293B)
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = if (wordWrapEnabled) {
                            Modifier.fillMaxSize().focusRequester(editorFocusRequester)
                        } else {
                            Modifier.width(IntrinsicSize.Max)
                                .fillMaxHeight()
                                .focusRequester(editorFocusRequester)
                        }
                    )
                }

                // Editor toolbar
                Spacer(modifier = Modifier.height(3.dp))
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    viewModel.undoNoteContent()?.let {
                                        currentFieldValue = TextFieldValue(it, TextRange(it.length))
                                    }
                                },
                                enabled = canUndoContent,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Undo,
                                    contentDescription = "Undo",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(
                                onClick = {
                                    viewModel.redoNoteContent()?.let {
                                        currentFieldValue = TextFieldValue(it, TextRange(it.length))
                                    }
                                },
                                enabled = canRedoContent,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Redo,
                                    contentDescription = "Redo",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            listOf(
                                CursorDirection.Up to Icons.Default.KeyboardArrowUp,
                                CursorDirection.Down to Icons.Default.KeyboardArrowDown,
                                CursorDirection.Left to Icons.Default.KeyboardArrowLeft,
                                CursorDirection.Right to Icons.Default.KeyboardArrowRight
                            ).forEach { (direction, icon) ->
                                IconButton(
                                    onClick = { moveCursor(direction) },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = "Move cursor ${direction.name.lowercase()}",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (showRenameDialog) {
                    AlertDialog(
                        onDismissRequest = { showRenameDialog = false },
                        title = { Text("Rename note") },
                        text = {
                            OutlinedTextField(
                                value = renameDraft,
                                onValueChange = { renameDraft = it },
                                singleLine = true,
                                label = { Text("File name") }
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    if (renameDraft.isBlank()) {
                                        Toast.makeText(context, "Please enter a valid title", Toast.LENGTH_SHORT).show()
                                    } else {
                                        noteTitle = renameDraft.trim()
                                        showRenameDialog = false
                                    }
                                }
                            ) {
                                Text("Done")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showRenameDialog = false }) {
                                Text("Cancel")
                            }
                        }
                    )
                }

                if (showUnsavedDialog) {
                    AlertDialog(
                        onDismissRequest = { showUnsavedDialog = false },
                        title = { Text("Save changes?") },
                        text = { Text("This note has unsaved changes.") },
                        confirmButton = {
                            TextButton(onClick = { saveNote(leaveAfterSave = true) }) {
                                Text("Save")
                            }
                        },
                        dismissButton = {
                            Row {
                                TextButton(
                                    onClick = {
                                        showUnsavedDialog = false
                                        viewModel.updateNoteContent(originalContent)
                                        onNavigateBack()
                                    }
                                ) {
                                    Text("Discard")
                                }
                                TextButton(onClick = { showUnsavedDialog = false }) {
                                    Text("Cancel")
                                }
                            }
                        }
                    )
                }
            }

            // Google Drive Save sliding banner notification
            AnimatedVisibility(
                visible = showSyncBanner,
                enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .align(Alignment.TopCenter)
            ) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = Color(0xFF065F46) // Emerald 800 (Success theme)
                    ),
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudDone,
                                contentDescription = "Cloud upload Success",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Column {
                            Text(
                                text = "Backup Sync Successful",
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "Zipped '$bannerNoteTitle' uploaded safely to your Google Drive folder.",
                                color = Color.White.copy(alpha = 0.8f),
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

private enum class CursorDirection {
    Up,
    Down,
    Left,
    Right
}

private fun moveCursorToAdjacentLine(text: String, cursor: Int, moveUp: Boolean): Int {
    val lineStart = text.lastIndexOf('\n', cursor - 1) + 1
    val lineEnd = text.indexOf('\n', cursor).let { if (it < 0) text.length else it }
    val column = cursor - lineStart

    return if (moveUp) {
        if (lineStart == 0) return cursor
        val previousLineEnd = lineStart - 1
        val previousLineStart = text.lastIndexOf('\n', previousLineEnd - 1) + 1
        (previousLineStart + column).coerceAtMost(previousLineEnd)
    } else {
        if (lineEnd == text.length) return cursor
        val nextLineStart = lineEnd + 1
        val nextLineEnd = text.indexOf('\n', nextLineStart).let { if (it < 0) text.length else it }
        (nextLineStart + column).coerceAtMost(nextLineEnd)
    }
}

// Custom visual transformation to dynamically highlight searched text in the active document block
class SearchHighlightResultTransformation(
    private val query: String,
    private val showLineNumbers: Boolean,
    private val lineNumberColor: Color,
    private val lineNumberBackground: Color,
    private val lineNumberFontSizeSp: Float,
    private val highlightColor: Color,
    private val textColor: Color
) : androidx.compose.ui.text.input.VisualTransformation {
    override fun filter(text: androidx.compose.ui.text.AnnotatedString): androidx.compose.ui.text.input.TransformedText {
        val rawText = text.text
        val transformedToOriginal = IntArray(rawText.length + 1)
        val builder = AnnotatedString.Builder()
        val lineNumberWidth = (rawText.count { it == '\n' } + 1).toString().length

        fun appendLineNumber(lineNumber: Int, originalOffset: Int) {
            val prefixStart = builder.length
            val number = lineNumber.toString().padStart(lineNumberWidth, ' ')
            builder.append(" $number ")
            builder.addStyle(
                style = SpanStyle(
                    color = lineNumberColor,
                    background = lineNumberBackground,
                    fontSize = (lineNumberFontSizeSp * 0.75f).sp,
                    fontFamily = FontFamily.Monospace
                ),
                start = prefixStart,
                end = builder.length
            )
            transformedToOriginal[originalOffset] = builder.length
        }

        var lineNumber = 1
        var index = 0
        while (index < rawText.length) {
            if (showLineNumbers && (index == 0 || rawText[index - 1] == '\n')) {
                appendLineNumber(lineNumber++, index)
            }
            transformedToOriginal[index] = builder.length
            builder.append(text.subSequence(index, index + 1))
            index++
            transformedToOriginal[index] = builder.length
        }

        if (showLineNumbers && (rawText.isEmpty() || rawText.endsWith('\n'))) {
            appendLineNumber(lineNumber, rawText.length)
        }

        if (query.isNotEmpty()) {
            var matchStart = rawText.indexOf(query, ignoreCase = true)
            while (matchStart >= 0) {
                val matchEnd = matchStart + query.length
                var segmentStart = matchStart
                for (matchIndex in matchStart until matchEnd) {
                    if (rawText[matchIndex] == '\n') {
                        if (segmentStart < matchIndex) {
                            builder.addStyle(
                                SpanStyle(background = highlightColor, color = textColor),
                                transformedToOriginal[segmentStart],
                                transformedToOriginal[matchIndex]
                            )
                        }
                        segmentStart = matchIndex + 1
                    }
                }
                if (segmentStart < matchEnd) {
                    builder.addStyle(
                        SpanStyle(background = highlightColor, color = textColor),
                        transformedToOriginal[segmentStart],
                        transformedToOriginal[matchEnd]
                    )
                }
                matchStart = rawText.indexOf(query, matchStart + query.length, ignoreCase = true)
            }
        }

        val offsetMapping = object : androidx.compose.ui.text.input.OffsetMapping {
            override fun originalToTransformed(offset: Int): Int =
                transformedToOriginal[offset.coerceIn(0, rawText.length)]

            override fun transformedToOriginal(offset: Int): Int {
                val transformedOffset = offset.coerceIn(0, builder.length)
                var low = 0
                var high = transformedToOriginal.size
                while (low < high) {
                    val middle = (low + high) / 2
                    if (transformedToOriginal[middle] < transformedOffset) {
                        low = middle + 1
                    } else {
                        high = middle
                    }
                }
                return low.coerceAtMost(rawText.length)
            }
        }

        return androidx.compose.ui.text.input.TransformedText(builder.toAnnotatedString(), offsetMapping)
    }
}
