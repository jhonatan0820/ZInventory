(function () {
  const TOKEN_KEY = 'zinventory.accessToken';
  const ROLE_IDS_KEY = 'zinventory.roleIds';
  const ACTIVITY_KEY = 'zinventory.lastActivity';
  const IDLE_LIMIT_MS = 2 * 60 * 1000;
  const WARNING_MS = 60 * 1000;
  const originalFetch = window.fetch.bind(window);
  const protectedPages = new Set(['/inventario.html', '/InformationGeneral.html', '/parametrizacion.html', '/movimientos.html', '/usuarios.html']);
  const publicEndpoints = new Set(['/Login', '/RecuperarPassword', '/ResetPassword']);
  let lastActivity = Number(sessionStorage.getItem(ACTIVITY_KEY)) || Date.now();
  let lastActivityEvent = 0;
  let lastRefresh = 0;
  let warningElement;
  let warningTimer;
  let warningCountdownInterval;
  let warningDeadline;
  let sessionEnding = false;
  let logoutInProgress = false;

  function getToken() {
    return sessionStorage.getItem(TOKEN_KEY);
  }

  function isTokenExpired(token) {
    try {
      const encodedPayload = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
      const paddedPayload = encodedPayload.padEnd(Math.ceil(encodedPayload.length / 4) * 4, '=');
      const bytes = Uint8Array.from(atob(paddedPayload), character => character.charCodeAt(0));
      const claims = JSON.parse(new TextDecoder().decode(bytes));
      return typeof claims.exp !== 'number' || Date.now() >= claims.exp * 1000;
    } catch (_) {
      return true;
    }
  }

  function getRoleIds() {
    try {
      return JSON.parse(sessionStorage.getItem(ROLE_IDS_KEY) || '[]');
    } catch (error) {
      console.error('No se pudieron leer los roles guardados.', error);
      return [];
    }
  }

  function clearSession() {
    sessionStorage.removeItem(TOKEN_KEY);
    sessionStorage.removeItem(ROLE_IDS_KEY);
    sessionStorage.removeItem('zinventory.roles');
    sessionStorage.removeItem(ACTIVITY_KEY);
  }

  function setSession(token, roleIds) {
    sessionStorage.setItem(TOKEN_KEY, token);
    sessionStorage.setItem(ROLE_IDS_KEY, JSON.stringify(roleIds));
    sessionStorage.removeItem('zinventory.roles');
    recordActivity();
  }

  function isProtectedPage(path) {
    return protectedPages.has(path);
  }

  function handleUnauthorized(path) {
    clearSession();
    if (isProtectedPage(path)) {
      window.location.replace('./index.html');
    }
  }

  window.fetch = function authenticatedFetch(input, options = {}) {
    const requestUrl = input instanceof Request ? input.url : input;
    const url = new URL(requestUrl, window.location.href);
    const headers = new Headers(input instanceof Request ? input.headers : undefined);
    new Headers(options.headers).forEach((value, key) => headers.set(key, value));
    const token = getToken();
    const isPublicEndpoint = publicEndpoints.has(url.pathname);

    if (url.origin === window.location.origin && token && !isPublicEndpoint) {
      if (isTokenExpired(token)) {
        clearSession();
        handleUnauthorized(window.location.pathname);
        return Promise.resolve(new Response(
          JSON.stringify({ ok: false, error: 'La sesión venció. Inicia sesión nuevamente.' }),
          { status: 401, headers: { 'Content-Type': 'application/json' } },
        ));
      }
      headers.set('Authorization', `Bearer ${token}`);
    }

    return originalFetch(input, { ...options, headers }).then(response => {
      const renewedToken = response.headers.get('X-Access-Token');
      if (renewedToken) {
        sessionStorage.setItem(TOKEN_KEY, renewedToken);
      }
      if (url.pathname === '/Logout' && response.ok) {
        clearSession();
      }
      if (response.status === 401 && token && !isPublicEndpoint) {
        handleUnauthorized(window.location.pathname);
      }
      return response;
    });
  };

  function applyRoleNavigation(roleIds) {
    const roleNames = { 1: 'ADMINISTRADOR', 2: 'CONSULTA', 3: 'INGRESOS', 4: 'VENTAS', 5: 'JEFE STOCK' };
    const assignedRoles = new Set((Array.isArray(roleIds) ? roleIds : [])
      .map(Number).filter(Number.isInteger));
    const hasRole = roleId => assignedRoles.has(roleId);
    const roleLabel = [...assignedRoles].map(id => roleNames[id]).filter(Boolean).join(', ') || 'Rol no disponible';
    document.querySelectorAll('[data-user-role]').forEach(element => {
      element.textContent = roleLabel;
    });
    const isAdmin = hasRole(1);
    const canReadReports = isAdmin || hasRole(5) || hasRole(2);
    const canReadMovements = isAdmin || hasRole(5);
    const canManageParametrizations = isAdmin || hasRole(5);
    document.querySelectorAll('a[href="./movimientos.html"]').forEach(link => {
      link.hidden = !canReadMovements;
      link.style.display = canReadMovements ? '' : 'none';
    });
    document.querySelectorAll('a[href="./InformationGeneral.html"]').forEach(link => {
      link.hidden = !canReadReports;
      link.style.display = canReadReports ? '' : 'none';
    });
    document.querySelectorAll('a[href="./parametrizacion.html"]').forEach(link => {
      link.hidden = !canManageParametrizations;
      link.style.display = canManageParametrizations ? '' : 'none';
    });
    document.querySelectorAll('a[href="./usuarios.html"]').forEach(link => {
      link.hidden = !isAdmin;
      link.style.display = isAdmin ? '' : 'none';
    });
    const deleteButton = document.getElementById('btnDelete');
    const cancelDeleteButton = document.getElementById('btnCancelDelete');
    if (deleteButton) {
      deleteButton.hidden = !isAdmin;
      deleteButton.style.display = isAdmin ? '' : 'none';
    }
    if (cancelDeleteButton && !isAdmin) {
      cancelDeleteButton.hidden = true;
      cancelDeleteButton.style.display = 'none';
    }
    if (window.location.pathname === '/movimientos.html' && !canReadMovements) {
      window.location.replace('./inventario.html');
      return;
    }
    if (window.location.pathname === '/InformationGeneral.html' && !canReadReports) {
      window.location.replace('./inventario.html');
    }
    if (window.location.pathname === '/parametrizacion.html' && !canManageParametrizations) {
      sessionStorage.setItem('zinventory.permissionNotice',
        'No tienes permisos para acceder a parametrización');
      window.location.replace('./inventario.html');
      return;
    }
    if (window.location.pathname === '/usuarios.html' && !isAdmin) {
      sessionStorage.setItem('zinventory.permissionNotice', 'Solo el administrador puede gestionar usuarios');
      window.location.replace('./inventario.html');
      return;
    }
    const permissionNotice = sessionStorage.getItem('zinventory.permissionNotice');
    if (permissionNotice) {
      sessionStorage.removeItem('zinventory.permissionNotice');
      window.showToast?.(permissionNotice, 'error');
    }
  }

  let inertBeforeWarning = [];

  function hideIdleWarning() {
    if (warningTimer) {
      clearTimeout(warningTimer);
      warningTimer = undefined;
    }
    if (warningCountdownInterval) {
      clearInterval(warningCountdownInterval);
      warningCountdownInterval = undefined;
    }
    warningDeadline = undefined;
    if (warningElement) {
      warningElement.remove();
      warningElement = undefined;
    }
    document.body.classList.remove('session-expiry-open');
    inertBeforeWarning.forEach(({ element, wasInert }) => { element.inert = wasInert; });
    inertBeforeWarning = [];
  }

  function recordActivity() {
    lastActivity = Date.now();
    sessionStorage.setItem(ACTIVITY_KEY, String(lastActivity));
    hideIdleWarning();
  }

  function showIdleWarning() {
    if (warningElement) return;
    warningElement = document.createElement('div');
    warningElement.setAttribute('role', 'alertdialog');
    warningElement.setAttribute('aria-modal', 'true');
    warningElement.setAttribute('aria-label', 'Sesión a punto de expirar');
    warningElement.className = 'session-expiry-warning';

    const dialog = document.createElement('section');
    dialog.className = 'session-expiry-dialog';
    const message = document.createElement('p');
    message.append(document.createTextNode('Tu sesión se cerrará por inactividad en '));
    const countdown = document.createElement('strong');
    countdown.className = 'session-expiry-countdown';
    countdown.setAttribute('aria-label', 'Tiempo restante');
    message.append(countdown, document.createTextNode('.'));
    const button = document.createElement('button');
    button.type = 'button';
    button.textContent = 'Aceptar';
    button.className = 'btn btn-primary';
    button.addEventListener('click', continueSession);

    dialog.append(message, button);
    warningElement.append(dialog);
    inertBeforeWarning = Array.from(document.body.children)
      .filter(element => element !== warningElement)
      .map(element => ({ element, wasInert: element.inert }));
    inertBeforeWarning.forEach(({ element }) => { element.inert = true; });
    document.body.classList.add('session-expiry-open');
    document.body.append(warningElement);
    button.focus();

    warningElement.addEventListener('keydown', event => {
      event.stopPropagation();
      if (event.key === 'Tab') {
        event.preventDefault();
        button.focus();
      } else if (event.key === 'Escape') {
        event.preventDefault();
      }
    });
    warningElement.addEventListener('click', event => {
      if (event.target === warningElement) {
        event.preventDefault();
        event.stopPropagation();
      }
    });

    warningDeadline = Date.now() + WARNING_MS;
    const updateCountdown = () => {
      const secondsLeft = Math.max(0, Math.ceil((warningDeadline - Date.now()) / 1000));
      countdown.textContent = `${secondsLeft} ${secondsLeft === 1 ? 'segundo' : 'segundos'}`;
    };
    updateCountdown();
    warningCountdownInterval = window.setInterval(updateCountdown, 250);
    warningTimer = window.setTimeout(endSessionForInactivity, WARNING_MS);
  }

  function continueSession() {
    if (!warningElement || sessionEnding) return;
    const button = warningElement.querySelector('button');
    if (!button || button.disabled) return;
    button.disabled = true;
    lastRefresh = Date.now();
    if (warningTimer) {
      clearTimeout(warningTimer);
      warningTimer = undefined;
    }
    window.fetch('/CheckSession')
      .then(response => {
        if (!response.ok) throw new Error('La sesión ya expiró');
        recordActivity();
      })
      .catch(error => {
        console.error('No se pudo continuar la sesión.', error);
        endSessionForInactivity();
      });
  }

  function endSessionForInactivity() {
    if (sessionEnding) return;
    sessionEnding = true;
    hideIdleWarning();
    const token = getToken();
    const headers = token ? { Authorization: `Bearer ${token}` } : {};
    originalFetch('/Logout', { method: 'POST', headers })
      .catch(error => console.error('No se pudo cerrar la sesión inactiva.', error))
      .finally(() => {
        clearSession();
        window.location.replace('./index.html');
      });
  }

  function initializeProtectedPage() {
    const path = window.location.pathname;
    if (!isProtectedPage(path)) return;
    if (!getToken()) {
      window.location.replace('./index.html');
      return;
    }

    applyRoleNavigation(getRoleIds());

    lastRefresh = Date.now();
    window.fetch('/CheckSession')
      .then(response => {
        if (!response.ok) throw new Error('La sesión no es válida');
        return response.json();
      })
      .then(session => {
        if (Array.isArray(session.roleIds)) {
          sessionStorage.setItem(ROLE_IDS_KEY, JSON.stringify(session.roleIds));
          applyRoleNavigation(session.roleIds);
        }
        const username = typeof session.usuario === 'string'
          ? session.usuario
          : (session.usuario?.nombre || session.usuario?.usuario || session.usuario?.username || session.usuario?.email);
        if (username) {
          const nameElement = document.getElementById('userName');
          const avatar = document.getElementById('userAvatar');
          if (nameElement) nameElement.textContent = username;
          if (avatar) avatar.textContent = username[0].toUpperCase();
        }
      })
      .catch(error => {
        console.error('No se pudo validar la sesión.', error);
        handleUnauthorized(path);
      });

    const countAsActivity = () => {
      const now = Date.now();
      if (now - lastActivityEvent < 1000) return;
      lastActivityEvent = now;
      if (warningElement) return;
      recordActivity();
      if (now - lastRefresh >= 60 * 1000) {
        lastRefresh = now;
        window.fetch('/CheckSession').catch(error => {
          console.error('No se pudo renovar la sesión activa.', error);
        });
      }
    };
    ['pointerdown', 'keydown', 'touchstart', 'wheel'].forEach(eventName => {
      window.addEventListener(eventName, countAsActivity, { capture: true, passive: true });
    });

    window.setInterval(() => {
      const inactiveFor = Date.now() - lastActivity;
      if (inactiveFor >= IDLE_LIMIT_MS) {
        endSessionForInactivity();
        return;
      }
      if (inactiveFor >= IDLE_LIMIT_MS - WARNING_MS) {
        showIdleWarning();
      }
    }, 1000);
  }

  window.authClient = { clearSession, getRoleIds, getToken, setSession };

  window.logout = async function logout() {
    if (logoutInProgress) return;
    const confirmed = await (window.showConfirm
      ? window.showConfirm('¿Deseas cerrar sesión?', { title: 'Cerrar sesión', okText: 'Cerrar sesión', danger: true })
      : Promise.resolve(window.confirm('¿Deseas cerrar sesión?')));
    if (!confirmed) return;

    logoutInProgress = true;
    const button = document.getElementById('btnLogout');
    if (button) button.disabled = true;
    try {
      await window.fetch('/Logout', { method: 'POST' });
    } catch (error) {
      console.error('No se pudo notificar el cierre de sesión al servidor.', error);
    } finally {
      clearSession();
      window.location.replace('./index.html');
    }
  };

  document.getElementById('btnLogout')?.addEventListener('click', event => {
    event.preventDefault();
    window.logout();
  });
  initializeProtectedPage();
})();




