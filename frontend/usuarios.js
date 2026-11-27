(() => {
  'use strict';

  const form = document.getElementById('createUserForm');
  const createButton = document.getElementById('createUserButton');
  const createError = document.getElementById('createUserError');
  const rows = document.getElementById('usersRows');
  const loading = document.getElementById('loadingOverlay');
  const roleNames = { 1: 'Administrador', 2: 'Consulta', 3: 'Ingresos', 4: 'Ventas', 5: 'Jefe de stock' };

  function setLoading(active) {
    loading.classList.toggle('active', active);
    loading.setAttribute('aria-hidden', String(!active));
  }

  function setStatus(message, kind = '', pendingInvitationId = null) {
    const status = document.getElementById('usersStatus');
    status.replaceChildren(document.createTextNode(message));
    if (pendingInvitationId != null) {
      const retry = element('button', 'btn btn-secondary users-status-action', 'Reenviar activación');
      retry.type = 'button';
      retry.addEventListener('click', () => resendInvitation(pendingInvitationId, retry));
      status.append(document.createTextNode(' '), retry);
    }
    status.className = `users-status${kind ? ` is-${kind}` : ''}`;
    status.hidden = !message;
  }

  async function request(url, options = {}) {
    const response = await window.fetch(url, options);
    let body = {};
    try { body = await response.json(); } catch { /* Respuesta vacía. */ }
    if (!response.ok || body.ok === false) {
      const error = new Error(body.error || body.message || `La solicitud falló (${response.status})`);
      error.status = response.status;
      throw error;
    }
    return body;
  }

  function element(tag, className, text) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text !== undefined) node.textContent = text;
    return node;
  }

  function renderUsers(users) {
    rows.replaceChildren();
    document.getElementById('usersCount').textContent = `${users.length} ${users.length === 1 ? 'usuario activo' : 'usuarios activos'}`;
    document.getElementById('usersEmpty').hidden = users.length > 0;
    users.forEach(user => {
      const row = document.createElement('tr');
      const account = element('td', 'user-name-cell');
      account.append(element('strong', '', user.usuario || 'Sin usuario'), element('small', '', `ID ${user.id}`));
      row.append(account, element('td', '', user.email || '—'));

      const roles = element('td');
      const roleList = element('div', 'user-role-list');
      (user.roles || (user.roleIds || []).map(id => roleNames[id])).filter(Boolean)
        .forEach(name => roleList.append(element('span', 'user-role-badge', name)));
      roles.append(roleList);
      row.append(roles);

      const state = element('td');
      state.append(element('span', 'user-state is-active', 'Activo'));
      row.append(state);

      const action = element('td');
      const button = element('button', 'btn btn-danger-soft', 'Eliminar');
      button.type = 'button';
      button.setAttribute('aria-label', `Desactivar a ${user.usuario}`);
      button.title = 'Elimina de la lista desactivando la cuenta';
      button.addEventListener('click', () => deactivateUser(user, button));
      action.append(button);
      row.append(action);
      rows.append(row);
    });
  }

  async function loadUsers() {
    setLoading(true);
    try {
      const users = await request('/Usuarios');
      renderUsers(Array.isArray(users) ? users : []);
    } catch (error) {
      setStatus(error.message || 'No se pudo cargar la lista de usuarios.', 'error');
    } finally {
      setLoading(false);
    }
  }

  async function resendInvitation(userId, button) {
    button.disabled = true;
    try {
      const result = await request(`/Usuarios/${encodeURIComponent(userId)}/invitation`, { method: 'POST' });
      setStatus(result.message || 'Se envió el enlace para activar la cuenta.', 'success');
    } catch (error) {
      setStatus(error.message || 'No se pudo reenviar el enlace.', 'error', userId);
    } finally {
      button.disabled = false;
    }
  }

  async function deactivateUser(user, button) {
    const confirmed = await window.showConfirm(
      `La cuenta de ${user.usuario} se desactivará y dejará de aparecer en la lista. Su registro y su historial se conservarán.`,
      { title: 'Eliminar usuario', okText: 'Sí, eliminar', cancelText: 'Cancelar', danger: true }
    );
    if (!confirmed) return;
    button.disabled = true;
    try {
      const result = await request(`/Usuarios/${encodeURIComponent(user.id)}`, { method: 'DELETE' });
      setStatus('');
      window.showToast(result.message || 'Usuario eliminado correctamente', 'success', 3500);
      await loadUsers();
    } catch (error) {
      setStatus(error.message || 'No se pudo desactivar el usuario.', 'error');
      button.disabled = false;
    }
  }

  form.addEventListener('submit', async event => {
    event.preventDefault();
    createError.hidden = true;
    const roleIds = [...form.querySelectorAll('input[name="roleIds"]:checked')].map(input => Number(input.value));
    if (!roleIds.length) {
      createError.textContent = 'Selecciona al menos un rol para la cuenta.';
      createError.hidden = false;
      return;
    }
    const payload = {
      usuario: document.getElementById('username').value.trim(),
      email: document.getElementById('email').value.trim(),
      roleIds,
    };
    createButton.disabled = true;
    createButton.textContent = 'Creando cuenta…';
    setLoading(true);
    try {
      const result = await request('/Usuarios', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(payload),
      });
      form.reset();
      if (result.invitationSent) {
        setStatus(`Cuenta ${result.usuario} creada como inactiva. Se envió el enlace para activarla y definir su contraseña.`, 'success');
      } else {
        setStatus(result.message || `La cuenta ${result.usuario} quedó pendiente de activación.`, 'error', result.id);
      }
      await loadUsers();
    } catch (error) {
      createError.textContent = error.message || 'No se pudo crear la cuenta.';
      createError.hidden = false;
    } finally {
      setLoading(false);
      createButton.disabled = false;
      createButton.innerHTML = '<span aria-hidden="true">＋</span> Crear cuenta y enviar invitación';
    }
  });

  document.getElementById('refreshUsers').addEventListener('click', loadUsers);
  loadUsers();
})();
