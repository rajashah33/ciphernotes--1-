package com.example.ui.editor

import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.FontDownload
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
    val currentFont by viewModel.currentFont.collectAsState()
    val uploadBannerEvent by viewModel.googleDriveUploadBanner.collectAsState(initial = "")

    var noteTitle by remember { mutableStateOf("") }
    var currentTextState by remember(noteContent) { mutableStateOf(noteContent) }

    var isSearchBarVisible by remember { mutableStateOf(false) }
    var editorSearchQuery by remember { mutableStateOf("") }

    // Sync Banner state
    var showSyncBanner by remember { mutableStateOf(false) }
    var bannerNoteTitle by remember { mutableStateOf("") }

    // Init title
    LaunchedEffect(activeNote) {
        noteTitle = activeNote?.title ?: ""
    }

    // Capture background Google Drive upload events to trigger sliding banner notification
    LaunchedEffect(uploadBannerEvent) {
        if (uploadBannerEvent.isNotBlank()) {
            bannerNoteTitle = uploadBannerEvent
            showSyncBanner = true
            delay(4000) // Display banner for 4 seconds
            showSyncBanner = false
        }
    }

    val selectedFontFamily = remember(currentFont) {
        when (currentFont) {
            "Monospace" -> FontFamily.Monospace
            "Serif" -> FontFamily.Serif
            "Cursive" -> FontFamily.Cursive
            else -> FontFamily.Default
        }
    }

    val wordCount = remember(currentTextState) {
        if (currentTextState.isBlank()) 0 else currentTextState.trim().split("\\s+".toRegex()).size
    }

    val charCount = currentTextState.length

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (activeNote != null) "Edit Note" else "New Note",
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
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

                    // Quick Font cycler inside header action
                    IconButton(
                        onClick = {
                            val fontList = listOf("Sans", "Serif", "Monospace", "Cursive")
                            val nextIndex = (fontList.indexOf(currentFont) + 1) % fontList.size
                            viewModel.changeFont(fontList[nextIndex])
                            Toast.makeText(context, "Writing style: ${fontList[nextIndex]}", Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Icon(imageVector = Icons.Default.FontDownload, contentDescription = "Cycle fonts in editor")
                    }

                    // Save note action
                    Button(
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFF43F5E), // Rose 500
                            contentColor = Color.White
                        ),
                        onClick = {
                            if (noteTitle.trim().isEmpty()) {
                                Toast.makeText(context, "Please enter a valid title", Toast.LENGTH_SHORT).show()
                            } else {
                                viewModel.saveActiveNote(noteTitle, currentTextState)
                                Toast.makeText(context, "Re-encrypting & Saving to zip...", Toast.LENGTH_SHORT).show()
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Icon(imageVector = Icons.Default.Save, contentDescription = "Save file", modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save", fontSize = 13.sp, fontWeight = FontWeight.Bold)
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
                .padding(innerPadding)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                // Title view
                OutlinedTextField(
                    value = noteTitle,
                    onValueChange = { noteTitle = it },
                    placeholder = { Text("Title of note...", style = MaterialTheme.typography.titleLarge.copy(color = Color(0xFF64748B))) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Divider(
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                    modifier = Modifier.padding(vertical = 8.dp)
                )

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
                OutlinedTextField(
                    value = currentTextState,
                    onValueChange = {
                        currentTextState = it
                        viewModel.updateNoteContent(it)
                    },
                    placeholder = { Text("Start drafting secure notes...", style = TextStyle(fontFamily = selectedFontFamily)) },
                    textStyle = TextStyle(
                        fontFamily = selectedFontFamily,
                        fontSize = 16.sp,
                        lineHeight = 24.sp,
                        color = MaterialTheme.colorScheme.onBackground
                    ),
                    visualTransformation = SearchHighlightResultTransformation(editorSearchQuery),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )

                // Footer Metadata statistics
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(text = "Words: $wordCount", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(text = "Chars: $charCount", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        
                        // Status indicator
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF38BDF8).copy(alpha = 0.15f))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "Enclave AES-256 Enabled",
                                fontSize = 10.sp,
                                color = Color(0xFF0EA5E9),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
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

// Custom visual transformation to dynamically highlight searched text in the active document block
class SearchHighlightResultTransformation(
    private val query: String,
    private val highlightColor: Color = Color(0xFFFACC15), // Amber 400
    private val textColor: Color = Color(0xFF1E293B) // Dark text for readability on gold highlight
) : androidx.compose.ui.text.input.VisualTransformation {
    override fun filter(text: androidx.compose.ui.text.AnnotatedString): androidx.compose.ui.text.input.TransformedText {
        if (query.isEmpty()) {
            return androidx.compose.ui.text.input.TransformedText(text, androidx.compose.ui.text.input.OffsetMapping.Identity)
        }

        val builder = androidx.compose.ui.text.AnnotatedString.Builder(text)
        val rawText = text.text
        var index = rawText.indexOf(query, ignoreCase = true)
        while (index != -1) {
            builder.addStyle(
                style = androidx.compose.ui.text.SpanStyle(
                    background = highlightColor,
                    color = textColor
                ),
                start = index,
                end = index + query.length
            )
            index = rawText.indexOf(query, index + query.length, ignoreCase = true)
        }
        return androidx.compose.ui.text.input.TransformedText(builder.toAnnotatedString(), androidx.compose.ui.text.input.OffsetMapping.Identity)
    }
}
