// Estado de la aplicación
const AppState = {
    isLoggedIn: false,
    userName: 'Usuario',
    groups: [],
    lists: [],
    templates: [],
    history: [],
    scheduled: [],
    settings: {
        intervalMin: 5,
        intervalMax: 20,
        pauseAfterGroups: 10,
        pauseMin: 10,
        pauseMax: 30,
        backgroundMode: false,
        keepScreenOn: true
    },
    isPublishing: false,
    selectedFiles: []
};

// Inicialización
document.addEventListener('DOMContentLoaded', () => {
    loadFromStorage();
    checkLoginStatus();
});

// Navegación entre pantallas
function showScreen(screenId) {
    document.querySelectorAll('.screen').forEach(screen => {
        screen.classList.remove('active');
    });
    document.getElementById(screenId).classList.add('active');
    
    if (screenId === 'screen-groups') {
        renderGroups();
        renderLists();
    } else if (screenId === 'screen-templates') {
        renderTemplates();
    } else if (screenId === 'screen-history') {
        renderHistory();
    } else if (screenId === 'screen-schedule') {
        renderScheduled();
    } else if (screenId === 'screen-settings') {
        loadSettings();
    }
}

// Verificar estado de login
function checkLoginStatus() {
    if (AppState.isLoggedIn) {
        showMainScreen();
    } else {
        document.getElementById('loginStatus').innerHTML = `
            <i class="fas fa-user-circle"></i>
            <span>No has iniciado sesión</span>
        `;
    }
}

// Iniciar login de Facebook
function startFacebookLogin() {
    if (window.AndroidInterface) {
        window.AndroidInterface.loginFacebook();
    } else {
        // Simulación para pruebas en navegador
        alert('En el dispositivo real, esto abrirá Facebook para iniciar sesión');
        simulateLogin();
    }
}

// Simular login (para pruebas)
function simulateLogin() {
    AppState.isLoggedIn = true;
    AppState.userName = 'Usuario de Prueba';
    saveToStorage();
    showMainScreen();
}

// Mostrar pantalla principal
function showMainScreen() {
    document.getElementById('userName').textContent = AppState.userName;
    showScreen('screen-main');
}

// Logout
function logout() {
    if (confirm('¿Cerrar sesión de Facebook?')) {
        AppState.isLoggedIn = false;
        AppState.userName = 'Usuario';
        saveToStorage();
        showScreen('screen-login');
        checkLoginStatus();
    }
}

// Cargar grupos desde Facebook
function loadGroups() {
    if (window.AndroidInterface) {
        window.AndroidInterface.loadGroups();
    } else {
        // Simulación
        AppState.groups = [
            { id: '1', name: 'Grupo de Ventas', member: true },
            { id: '2', name: 'Grupo de Tecnología', member: true },
            { id: '3', name: 'Grupo de Música', member: true }
        ];
        saveToStorage();
        renderGroups();
    }
}

// Renderizar grupos
function renderGroups() {
    const container = document.getElementById('groupsList');
    
    if (AppState.groups.length === 0) {
        container.innerHTML = `
            <div class="empty-state">
                <i class="fas fa-users"></i>
                <p>No hay grupos cargados</p>
                <button class="btn-link" onclick="loadGroups()">Cargar ahora</button>
            </div>
        `;
        return;
    }
    
    container.innerHTML = AppState.groups.map(group => `
        <div class="group-item">
            <input type="checkbox" id="group-${group.id}" ${group.selected ? 'checked' : ''} 
                   onchange="toggleGroup('${group.id}')">
            <label for="group-${group.id}">${group.name}</label>
        </div>
    `).join('');
}

// Toggle grupo
function toggleGroup(groupId) {
    const group = AppState.groups.find(g => g.id === groupId);
    if (group) {
        group.selected = !group.selected;
        saveToStorage();
    }
}

// Crear lista
function createList() {
    const name = document.getElementById('newListName').value.trim();
    if (!name) {
        alert('Ingresa un nombre para la lista');
        return;
    }
    
    AppState.lists.push({
        id: Date.now().toString(),
        name: name,
        groupIds: []
    });
    
    document.getElementById('newListName').value = '';
    saveToStorage();
    renderLists();
}

// Renderizar listas
function renderLists() {
    const container = document.getElementById('listsContainer');
    
    if (AppState.lists.length === 0) {
        container.innerHTML = '<p style="text-align: center; color: var(--text-secondary);">No hay listas creadas</p>';
        return;
    }
    
    container.innerHTML = AppState.lists.map(list => `
        <div class="list-item">
            <i class="fas fa-list"></i>
            <span>${list.name}</span>
            <button class="btn-icon" onclick="deleteList('${list.id}')" style="margin-left: auto;">
                <i class="fas fa-trash"></i>
            </button>
        </div>
    `).join('');
}

// Eliminar lista
function deleteList(listId) {
    AppState.lists = AppState.lists.filter(l => l.id !== listId);
    saveToStorage();
    renderLists();
}

// Seleccionar archivos
function selectFiles() {
    if (window.AndroidInterface) {
        window.AndroidInterface.selectFiles();
    } else {
        alert('En el dispositivo real, esto abrirá el selector de archivos');
    }
}

// Iniciar publicación
function startPublishing() {
    const text = document.getElementById('publishText').value.trim();
    const groupList = document.getElementById('groupList').value;
    
    if (!text) {
        alert('Escribe un mensaje para publicar');
        return;
    }
    
    if (!groupList) {
        alert('Selecciona una lista de grupos');
        return;
    }
    
    if (window.AndroidInterface) {
        window.AndroidInterface.startPublishing(text, groupList, JSON.stringify(AppState.selectedFiles));
    } else {
        alert('Simulación: Publicando en grupos...');
    }
}

// Cancelar publicación
function cancelPublishing() {
    AppState.isPublishing = false;
    document.getElementById('progressModal').classList.remove('active');
    
    if (window.AndroidInterface) {
        window.AndroidInterface.cancelPublishing();
    }
}

// Captcha resuelto
function captchaResolved() {
    document.getElementById('captchaModal').classList.remove('active');
    
    if (window.AndroidInterface) {
        window.AndroidInterface.captchaResolved();
    }
}

// Guardar plantilla
function saveTemplate() {
    const name = document.getElementById('templateName').value.trim();
    const text = document.getElementById('templateText').value.trim();
    
    if (!name || !text) {
        alert('Completa el nombre y el texto de la plantilla');
        return;
    }
    
    AppState.templates.push({
        id: Date.now().toString(),
        name: name,
        text: text
    });
    
    document.getElementById('templateName').value = '';
    document.getElementById('templateText').value = '';
    saveToStorage();
    renderTemplates();
}

// Renderizar plantillas
function renderTemplates() {
    const container = document.getElementById('templatesList');
    
    if (AppState.templates.length === 0) {
        container.innerHTML = '<p style="text-align: center; color: var(--text-secondary);">No hay plantillas guardadas</p>';
        return;
    }
    
    container.innerHTML = AppState.templates.map(template => `
        <div class="template-item">
            <div style="flex: 1;">
                <strong>${template.name}</strong>
                <p style="font-size: 12px; color: var(--text-secondary); margin-top: 5px;">
                    ${template.text.substring(0, 50)}...
                </p>
            </div>
            <button class="btn-icon" onclick="deleteTemplate('${template.id}')">
                <i class="fas fa-trash"></i>
            </button>
        </div>
    `).join('');
}

// Eliminar plantilla
function deleteTemplate(templateId) {
    AppState.templates = AppState.templates.filter(t => t.id !== templateId);
    saveToStorage();
    renderTemplates();
}

// Programar publicación
function schedulePublish() {
    const dateTime = document.getElementById('scheduleDateTime').value;
    const text = document.getElementById('scheduleText').value.trim();
    const groupList = document.getElementById('scheduleGroupList').value;
    
    if (!dateTime || !text || !groupList) {
        alert('Completa todos los campos');
        return;
    }
    
    AppState.scheduled.push({
        id: Date.now().toString(),
        dateTime: dateTime,
        text: text,
        groupList: groupList
    });
    
    document.getElementById('scheduleDateTime').value = '';
    document.getElementById('scheduleText').value = '';
    saveToStorage();
    renderScheduled();
}

// Renderizar programadas
function renderScheduled() {
    const container = document.getElementById('scheduledList');
    
    if (AppState.scheduled.length === 0) {
        container.innerHTML = '<p style="text-align: center; color: var(--text-secondary);">No hay publicaciones programadas</p>';
        return;
    }
    
    container.innerHTML = AppState.scheduled.map(item => `
        <div class="scheduled-item">
            <i class="fas fa-calendar"></i>
            <div style="flex: 1;">
                <strong>${new Date(item.dateTime).toLocaleString()}</strong>
                <p style="font-size: 12px; color: var(--text-secondary);">${item.text.substring(0, 30)}...</p>
            </div>
            <button class="btn-icon" onclick="deleteScheduled('${item.id}')">
                <i class="fas fa-trash"></i>
            </button>
        </div>
    `).join('');
}

// Eliminar programada
function deleteScheduled(id) {
    AppState.scheduled = AppState.scheduled.filter(s => s.id !== id);
    saveToStorage();
    renderScheduled();
}

// Guardar configuración
function saveSettings() {
    AppState.settings = {
        intervalMin: parseInt(document.getElementById('intervalMin').value),
        intervalMax: parseInt(document.getElementById('intervalMax').value),
        pauseAfterGroups: parseInt(document.getElementById('pauseAfterGroups').value),
        pauseMin: parseInt(document.getElementById('pauseMin').value),
        pauseMax: parseInt(document.getElementById('pauseMax').value),
        backgroundMode: document.getElementById('backgroundMode').checked,
        keepScreenOn: document.getElementById('keepScreenOn').checked
    };
    
    saveToStorage();
    alert('Configuración guardada');
}

// Cargar configuración
function loadSettings() {
    document.getElementById('intervalMin').value = AppState.settings.intervalMin;
    document.getElementById('intervalMax').value = AppState.settings.intervalMax;
    document.getElementById('pauseAfterGroups').value = AppState.settings.pauseAfterGroups;
    document.getElementById('pauseMin').value = AppState.settings.pauseMin;
    document.getElementById('pauseMax').value = AppState.settings.pauseMax;
    document.getElementById('backgroundMode').checked = AppState.settings.backgroundMode;
    document.getElementById('keepScreenOn').checked = AppState.settings.keepScreenOn;
}

// Limpiar historial
function clearHistory() {
    if (confirm('¿Eliminar todo el historial?')) {
        AppState.history = [];
        saveToStorage();
        renderHistory();
    }
}

// Renderizar historial
function renderHistory() {
    const container = document.getElementById('historyList');
    
    if (AppState.history.length === 0) {
        container.innerHTML = `
            <div class="empty-state">
                <i class="fas fa-history"></i>
                <p>No hay publicaciones en el historial</p>
            </div>
        `;
        return;
    }
    
    container.innerHTML = AppState.history.map(item => `
        <div class="history-item">
            <i class="fas fa-${item.success ? 'check-circle' : 'times-circle'}" 
               style="color: ${item.success ? 'var(--success)' : 'var(--danger)'}"></i>
            <div style="flex: 1;">
                <strong>${item.groupName}</strong>
                <p style="font-size: 12px; color: var(--text-secondary);">
                    ${new Date(item.timestamp).toLocaleString()}
                </p>
            </div>
        </div>
    `).join('');
}

// Almacenamiento local
function saveToStorage() {
    localStorage.setItem('zulribotface_state', JSON.stringify(AppState));
}

function loadFromStorage() {
    const saved = localStorage.getItem('zulribotface_state');
    if (saved) {
        const parsed = JSON.parse(saved);
        Object.assign(AppState, parsed);
    }
}

// Funciones expuestas para Android
window.appCallbacks = {
    onLoginSuccess: (userName) => {
        AppState.isLoggedIn = true;
        AppState.userName = userName;
        saveToStorage();
        showMainScreen();
    },
    
    onGroupsLoaded: (groups) => {
        AppState.groups = groups;
        saveToStorage();
        renderGroups();
    },
    
    onPublishProgress: (current, total, groupName, success) => {
        const progress = (current / total) * 100;
        document.getElementById('progressFill').style.width = `${progress}%`;
        document.getElementById('progressText').textContent = 
            `Publicando en ${current} de ${total} grupos`;
        
        const details = document.getElementById('progressDetails');
        const item = document.createElement('div');
        item.className = `progress-item ${success ? 'success' : 'error'}`;
        item.textContent = `${success ? '✓' : '✗'} ${groupName}`;
        details.appendChild(item);
    },
    
    onPublishComplete: (successCount, failCount) => {
        document.getElementById('progressText').textContent = 
            `Completado: ${successCount} éxitos, ${failCount} fallos`;
        document.getElementById('progressModal').classList.remove('active');
    },
    
    onCaptchaRequired: () => {
        document.getElementById('captchaModal').classList.add('active');
    }
};