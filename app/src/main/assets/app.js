const AppState = {
    isLoggedIn: false, userName: 'Usuario', userPhoto: '',
    groups: [], lists: [], templates: [], history: [], scheduled: [],
    settings: { intervalMin: 5, intervalMax: 20, pauseAfterGroups: 10, pauseMin: 10, pauseMax: 30, backgroundMode: false, keepScreenOn: true },
    selectedFiles: [],
    currentListId: null
};

document.addEventListener('DOMContentLoaded', () => {
    loadFromStorage();
    if (AppState.isLoggedIn) showMainScreen();
});

window.appCallbacks = {
    onAlreadyLoggedIn: (name, photo, ok) => {
        if (ok) {
            AppState.isLoggedIn = true;
            AppState.userName = name;
            AppState.userPhoto = photo || '';
            saveToStorage();
            showMainScreen();
        }
    },
    onGroupCaptured: (id, name, url) => {
        // Verificar si ya existe en la lista actual
        if (AppState.currentListId) {
            const list = AppState.lists.find(l => l.id === AppState.currentListId);
            if (list) {
                const exists = list.groupIds.find(g => g.id === id);
                if (!exists) {
                    list.groupIds.push({ id, name, url });
                    saveToStorage();
                    renderLists();
                    
                    // Mostrar toast
                    const toast = document.createElement('div');
                    toast.style.cssText = 'position: fixed; bottom: 80px; left: 50%; transform: translateX(-50%); background: var(--success); color: white; padding: 12px 24px; border-radius: 25px; z-index: 1000; font-size: 14px; box-shadow: 0 4px 12px rgba(0,0,0,0.3);';
                    toast.textContent = '✓ Grupo agregado: ' + name;
                    document.body.appendChild(toast);
                    setTimeout(() => toast.remove(), 2000);
                } else {
                    const toast = document.createElement('div');
                    toast.style.cssText = 'position: fixed; bottom: 80px; left: 50%; transform: translateX(-50%); background: var(--warning); color: white; padding: 12px 24px; border-radius: 25px; z-index: 1000; font-size: 14px; box-shadow: 0 4px 12px rgba(0,0,0,0.3);';
                    toast.textContent = '⚠ Grupo ya está en la lista';
                    document.body.appendChild(toast);
                    setTimeout(() => toast.remove(), 2000);
                }
            }
        }
    },
    onPublishStart: (total) => {
        document.getElementById('progressFill').style.width = '0%';
        document.getElementById('progressText').textContent = 'Iniciando publicación en ' + total + ' grupos...';
        document.getElementById('progressDetails').innerHTML = '';
        document.getElementById('progressModal').classList.add('active');
    },
    onPublishProgress: (c, t, name, ok) => {
        document.getElementById('progressFill').style.width = (c / t * 100) + '%';
        document.getElementById('progressText').textContent = 'Publicando ' + c + '/' + t;
        const d = document.createElement('div');
        d.className = 'progress-item ' + (ok ? 'success' : 'error');
        d.textContent = (ok ? '✓ ' : '✗ ') + name;
        document.getElementById('progressDetails').appendChild(d);
        document.getElementById('progressDetails').scrollTop = document.getElementById('progressDetails').scrollHeight;
    },
    onLongPause: (minutes) => {
        document.getElementById('progressText').textContent = '⏸ Pausa larga de ' + minutes + ' minutos...';
    },
    onPublishComplete: (s, f) => {
        document.getElementById('progressText').textContent = '✅ Completado: ' + s + ' éxitos, ' + f + ' fallos';
        AppState.history.unshift({ groupName: s + ' grupos', success: f === 0, timestamp: Date.now() });
        saveToStorage();
        setTimeout(() => document.getElementById('progressModal').classList.remove('active'), 3000);
    },
    onCaptchaRequired: () => document.getElementById('captchaModal').classList.add('active')
};

function showScreen(id) {
    document.querySelectorAll('.screen').forEach(s => s.classList.remove('active'));
    document.getElementById(id).classList.add('active');
    if (id === 'screen-lists') renderLists();
    if (id === 'screen-templates') renderTemplates();
    if (id === 'screen-history') renderHistory();
    if (id === 'screen-schedule') renderScheduled();
    if (id === 'screen-settings') loadSettingsUI();
    if (id === 'screen-publish') updateGroupList();
}

function startFacebookLogin() {
    const b = document.getElementById('btnLogin');
    b.innerHTML = '<i class="fas fa-circle-notch fa-spin"></i> Conectando...';
    b.disabled = true;
    if (window.AndroidInterface) window.AndroidInterface.loginFacebook();
}

function backToApp() { if (window.AndroidInterface) window.AndroidInterface.backToApp(); }

function showMainScreen() {
    document.getElementById('userName').textContent = AppState.userName;
    const avatar = document.getElementById('userAvatar');
    if (AppState.userPhoto && avatar) {
        avatar.innerHTML = '<img src="' + AppState.userPhoto + '" style="width:100%;height:100%;border-radius:50%;object-fit:cover;">';
    }
    showScreen('screen-main');
}

function logout() {
    if (!confirm('¿Cerrar sesión?')) return;
    AppState.isLoggedIn = false; AppState.userName = 'Usuario'; AppState.userPhoto = ''; saveToStorage();
    if (window.AndroidInterface) window.AndroidInterface.logoutFacebook();
    showScreen('screen-login');
    const b = document.getElementById('btnLogin');
    b.innerHTML = '<i class="fab fa-facebook-f"></i> Iniciar sesión con Facebook';
    b.disabled = false;
}

function showFacebookGroups() {
    if (window.AndroidInterface) window.AndroidInterface.showFacebookGroups();
}

function showFacebookGroupsForList() {
    AppState.currentListId = document.getElementById('currentListName').dataset.listId;
    if (window.AndroidInterface) window.AndroidInterface.showFacebookGroups();
}

function finishAddingGroups() {
    AppState.currentListId = null;
    document.getElementById('addGroupsSection').style.display = 'none';
    if (window.AndroidInterface) window.AndroidInterface.hideFacebookGroups();
    renderLists();
}

function createList() {
    const name = document.getElementById('newListName').value.trim();
    if (!name) return alert('Ponle nombre a la lista');
    const list = { id: Date.now().toString(), name, groupIds: [] };
    AppState.lists.push(list);
    document.getElementById('newListName').value = '';
    saveToStorage();
    renderLists();
}

function renderLists() {
    const c = document.getElementById('listsContainer');
    if (!AppState.lists.length) { 
        c.innerHTML = '<p class="hint">No hay listas creadas</p>'; 
        return; 
    }
    c.innerHTML = AppState.lists.map(l => 
        '<div class="list-item">' +
        '<i class="fas fa-list"></i>' +
        '<span style="flex:1">' + escapeHtml(l.name) + ' (' + l.groupIds.length + ' grupos)</span>' +
        '<button class="btn-icon" onclick="editList(\'' + l.id + '\')" style="margin-right: 5px;"><i class="fas fa-edit"></i></button>' +
        '<button class="btn-icon" onclick="deleteList(\'' + l.id + '\')"><i class="fas fa-trash"></i></button>' +
        '</div>'
    ).join('');
}

function editList(id) {
    const list = AppState.lists.find(l => l.id === id);
    if (!list) return;
    
    document.getElementById('currentListName').textContent = list.name;
    document.getElementById('currentListName').dataset.listId = id;
    document.getElementById('addGroupsSection').style.display = 'block';
    
    // Mostrar grupos en la lista
    const groupsHtml = list.groupIds.length > 0 
        ? list.groupIds.map(g => 
            '<div class="group-item">' +
            '<label for="g-' + g.id + '">' + escapeHtml(g.name) + '</label>' +
            '<button class="btn-icon" onclick="removeGroupFromList(\'' + id + '\', \'' + g.id + '\')"><i class="fas fa-times"></i></button>' +
            '</div>'
          ).join('')
        : '<p class="hint">No hay grupos en esta lista. Toca "Ver y agregar grupos" para agregar.</p>';
    
    const groupsContainer = document.createElement('div');
    groupsContainer.id = 'listGroupsContainer';
    groupsContainer.innerHTML = groupsHtml;
    groupsContainer.style.marginTop = '15px';
    
    const existing = document.getElementById('listGroupsContainer');
    if (existing) existing.remove();
    
    document.getElementById('addGroupsSection').appendChild(groupsContainer);
}

function removeGroupFromList(listId, groupId) {
    const list = AppState.lists.find(l => l.id === listId);
    if (list) {
        list.groupIds = list.groupIds.filter(g => g.id !== groupId);
        saveToStorage();
        editList(listId);
    }
}

function deleteList(id) {
    if (!confirm('¿Eliminar esta lista?')) return;
    AppState.lists = AppState.lists.filter(l => l.id !== id);
    saveToStorage();
    renderLists();
}

function updateGroupList() {
    const sel = document.getElementById('groupList');
    sel.innerHTML = '<option value="">-- Selecciona una lista --</option>' +
        AppState.lists.map(l => '<option value="' + l.id + '">' + escapeHtml(l.name) + ' (' + l.groupIds.length + ' grupos)</option>').join('');
}

function selectFiles() { if (window.AndroidInterface) window.AndroidInterface.selectFiles(); }

function startPublishing() {
    const text = document.getElementById('publishText').value.trim();
    const listId = document.getElementById('groupList').value;
    if (!text) return alert('Escribe un mensaje');
    if (!listId) return alert('Selecciona una lista');
    
    const list = AppState.lists.find(l => l.id === listId);
    if (!list || list.groupIds.length === 0) return alert('La lista no tiene grupos');
    
    const groupsJson = JSON.stringify(list.groupIds);
    const settingsJson = JSON.stringify(AppState.settings);
    
    if (window.AndroidInterface) window.AndroidInterface.startPublishing(text, groupsJson, settingsJson);
}

function cancelPublishing() {
    if (confirm('¿Cancelar publicación?')) {
        document.getElementById('progressModal').classList.remove('active');
        if (window.AndroidInterface) window.AndroidInterface.cancelPublishing();
    }
}

function captchaResolved() { document.getElementById('captchaModal').classList.remove('active'); if (window.AndroidInterface) window.AndroidInterface.captchaResolved(); }

function saveTemplate() {
    const n = document.getElementById('templateName').value.trim();
    const t = document.getElementById('templateText').value.trim();
    if (!n || !t) return alert('Completa nombre y texto');
    AppState.templates.push({ id: Date.now().toString(), name: n, text: t });
    document.getElementById('templateName').value = '';
    document.getElementById('templateText').value = '';
    saveToStorage(); renderTemplates();
}

function renderTemplates() {
    const c = document.getElementById('templatesList');
    if (!AppState.templates.length) { c.innerHTML = '<p class="hint">No hay plantillas</p>'; return; }
    c.innerHTML = AppState.templates.map(t => 
        '<div class="template-item"><div style="flex:1"><strong>' + escapeHtml(t.name) + '</strong><p class="hint">' + escapeHtml(t.text.substring(0, 60)) + '...</p></div><button class="btn-icon" onclick="useTemplate(\'' + t.id + '\')"><i class="fas fa-check"></i></button><button class="btn-icon" onclick="deleteTemplate(\'' + t.id + '\')"><i class="fas fa-trash"></i></button></div>'
    ).join('');
}

function useTemplate(id) {
    const t = AppState.templates.find(x => x.id === id);
    if (t) { document.getElementById('publishText').value = t.text; showScreen('screen-publish'); }
}

function deleteTemplate(id) { AppState.templates = AppState.templates.filter(t => t.id !== id); saveToStorage(); renderTemplates(); }

function schedulePublish() {
    const d = document.getElementById('scheduleDateTime').value;
    const t = document.getElementById('scheduleText').value.trim();
    const g = document.getElementById('scheduleGroupList').value;
    if (!d || !t || !g) return alert('Completa todos los campos');
    AppState.scheduled.push({ id: Date.now().toString(), dateTime: d, text: t, groupList: g });
    document.getElementById('scheduleDateTime').value = '';
    document.getElementById('scheduleText').value = '';
    saveToStorage(); renderScheduled();
}

function renderScheduled() {
    const c = document.getElementById('scheduledList');
    if (!AppState.scheduled.length) { c.innerHTML = '<p class="hint">No hay programaciones</p>'; return; }
    c.innerHTML = AppState.scheduled.map(s => 
        '<div class="scheduled-item"><i class="fas fa-calendar"></i><div style="flex:1"><strong>' + new Date(s.dateTime).toLocaleString() + '</strong><p class="hint">' + escapeHtml(s.text.substring(0, 40)) + '</p></div><button class="btn-icon" onclick="deleteScheduled(\'' + s.id + '\')"><i class="fas fa-trash"></i></button></div>'
    ).join('');
}

function deleteScheduled(id) { AppState.scheduled = AppState.scheduled.filter(s => s.id !== id); saveToStorage(); renderScheduled(); }

function saveSettings() {
    AppState.settings = {
        intervalMin: parseInt(document.getElementById('intervalMin').value) || 5,
        intervalMax: parseInt(document.getElementById('intervalMax').value) || 20,
        pauseAfterGroups: parseInt(document.getElementById('pauseAfterGroups').value) || 10,
        pauseMin: parseInt(document.getElementById('pauseMin').value) || 10,
        pauseMax: parseInt(document.getElementById('pauseMax').value) || 30,
        backgroundMode: document.getElementById('backgroundMode').checked,
        keepScreenOn: document.getElementById('keepScreenOn').checked
    };
    saveToStorage(); alert('✓ Configuración guardada');
}

function loadSettingsUI() {
    const s = AppState.settings;
    document.getElementById('intervalMin').value = s.intervalMin;
    document.getElementById('intervalMax').value = s.intervalMax;
    document.getElementById('pauseAfterGroups').value = s.pauseAfterGroups;
    document.getElementById('pauseMin').value = s.pauseMin;
    document.getElementById('pauseMax').value = s.pauseMax;
    document.getElementById('backgroundMode').checked = s.backgroundMode;
    document.getElementById('keepScreenOn').checked = s.keepScreenOn;
}

function clearHistory() { if (confirm('¿Borrar historial?')) { AppState.history = []; saveToStorage(); renderHistory(); } }

function renderHistory() {
    const c = document.getElementById('historyList');
    if (!AppState.history.length) { c.innerHTML = '<div class="empty-state"><i class="fas fa-history"></i><p>Sin publicaciones</p></div>'; return; }
    c.innerHTML = AppState.history.map(h => 
        '<div class="history-item"><i class="fas fa-' + (h.success ? 'check-circle' : 'times-circle') + '" style="color:' + (h.success ? 'var(--success)' : 'var(--danger)') + '"></i><div style="flex:1"><strong>' + escapeHtml(h.groupName) + '</strong><p class="hint">' + new Date(h.timestamp).toLocaleString() + '</p></div></div>'
    ).join('');
}

function saveToStorage() { try { localStorage.setItem('zulribotface_state', JSON.stringify(AppState)); } catch(e) {} }
function loadFromStorage() { try { const s = localStorage.getItem('zulribotface_state'); if (s) Object.assign(AppState, JSON.parse(s)); } catch(e) {} }
function escapeHtml(str) { return String(str).replace(/[&<>"']/g, m => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[m])); }