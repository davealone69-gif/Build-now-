package com.davealone69.githubboss

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Help
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.davealone69.githubboss.data.ApiResult
import com.davealone69.githubboss.data.GitHubRepo
import com.davealone69.githubboss.ui.AuthState
import com.davealone69.githubboss.ui.BuilderScreen
import com.davealone69.githubboss.ui.GitHubViewModel
import com.davealone69.githubboss.ui.HelpScreen
import com.davealone69.githubboss.ui.LocalBuildScreen

class MainActivity : ComponentActivity() {
    private val viewModel: GitHubViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    GitHubBossApp(viewModel = viewModel)
                }
            }
        }
    }
}

private enum class AppTab { Repos, Builder, LocalBuild, Help }
private enum class LocalTab { Build, Help }

@Composable
fun GitHubBossApp(viewModel: GitHubViewModel) {
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val reposState by viewModel.reposState.collectAsStateWithLifecycle()
    var tab by remember { mutableStateOf(AppTab.Repos) }
    var localTab by remember { mutableStateOf(LocalTab.Build) }

    when (val state = authState) {
        is AuthState.Unauthenticated,
        is AuthState.Error -> {
            Scaffold(
                bottomBar = {
                    NavigationBar {
                        NavigationBarItem(
                            selected = localTab == LocalTab.Build,
                            onClick = { localTab = LocalTab.Build },
                            icon = { Icon(Icons.Default.Build, contentDescription = "Build Now") },
                            label = { Text("Build Now") }
                        )
                        NavigationBarItem(
                            selected = localTab == LocalTab.Help,
                            onClick = { localTab = LocalTab.Help },
                            icon = { Icon(Icons.Default.Help, contentDescription = "Help") },
                            label = { Text("Help") }
                        )
                    }
                }
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding)) {
                    when (localTab) {
                        LocalTab.Build -> LocalBuildScreen()
                        LocalTab.Help -> HelpScreen(viewModel = viewModel)
                    }
                }
            }
        }
        is AuthState.Authenticating -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        is AuthState.Authenticated -> {
            Scaffold(
                bottomBar = {
                    NavigationBar {
                        NavigationBarItem(
                            selected = tab == AppTab.Repos,
                            onClick = { tab = AppTab.Repos },
                            icon = { Icon(Icons.Default.Home, contentDescription = "Repos") },
                            label = { Text("Repos") }
                        )
                        NavigationBarItem(
                            selected = tab == AppTab.Builder,
                            onClick = { tab = AppTab.Builder },
                            icon = { Icon(Icons.Default.AutoAwesome, contentDescription = "Builder") },
                            label = { Text("Builder") }
                        )
                        NavigationBarItem(
                            selected = tab == AppTab.LocalBuild,
                            onClick = { tab = AppTab.LocalBuild },
                            icon = { Icon(Icons.Default.Build, contentDescription = "Build Now") },
                            label = { Text("Build Now") }
                        )
                        NavigationBarItem(
                            selected = tab == AppTab.Help,
                            onClick = { tab = AppTab.Help },
                            icon = { Icon(Icons.Default.Help, contentDescription = "Help") },
                            label = { Text("Help") }
                        )
                    }
                }
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding)) {
                    when (tab) {
                        AppTab.Repos -> HomeScreen(
                            userLogin = state.user.login,
                            reposState = reposState,
                            onRefresh = { viewModel.refreshData() },
                            onLogout = { viewModel.logout() }
                        )
                        AppTab.Builder -> BuilderScreen(viewModel = viewModel)
                        AppTab.LocalBuild -> LocalBuildScreen()
                        AppTab.Help -> HelpScreen(viewModel = viewModel)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    errorMessage: String?,
    isLoading: Boolean,
    onLogin: (String) -> Unit
) {
    var token by remember { mutableStateOf("") }
    val focusManager = LocalFocusManager.current

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Build Now") })
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = "Sign in with Personal Access Token",
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Scopes needed: repo, workflow, read:user, notifications",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))

            OutlinedTextField(
                value = token,
                onValueChange = { token = it },
                label = { Text("GitHub PAT") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = {
                        focusManager.clearFocus()
                        if (token.isNotBlank()) onLogin(token)
                    }
                ),
                modifier = Modifier.fillMaxWidth(),
                enabled = !isLoading
            )

            if (!errorMessage.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = errorMessage,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            Spacer(Modifier.height(24.dp))
            Button(
                onClick = { onLogin(token) },
                enabled = token.isNotBlank() && !isLoading,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Login")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    userLogin: String,
    reposState: ApiResult<List<GitHubRepo>>,
    onRefresh: () -> Unit,
    onLogout: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("@$userLogin") },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                    IconButton(onClick = onLogout) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Logout")
                    }
                }
            )
        }
    ) { padding ->
        when (reposState) {
            is ApiResult.Loading -> {
                Box(
                    Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
            is ApiResult.Error -> {
                Box(
                    Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(reposState.message, color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = onRefresh) { Text("Retry") }
                    }
                }
            }
            is ApiResult.Success -> {
                val repos = reposState.data
                if (repos.isEmpty()) {
                    Box(
                        Modifier.fillMaxSize().padding(padding),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("No repositories found")
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(repos, key = { it.id }) { repo ->
                            RepoCard(repo)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RepoCard(repo: GitHubRepo) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = repo.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (repo.private) {
                    AssistChip(
                        onClick = {},
                        label = { Text("Private") }
                    )
                }
            }
            if (!repo.description.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = repo.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("★ ${repo.stargazersCount}", style = MaterialTheme.typography.labelMedium)
                Text("⑂ ${repo.forksCount}", style = MaterialTheme.typography.labelMedium)
                if (!repo.language.isNullOrBlank()) {
                    Text(repo.language, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
