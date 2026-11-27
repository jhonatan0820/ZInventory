(function () {
  'use strict';

  const home = document.getElementById('catalogHome');
  const detail = document.getElementById('catalogDetail');
  const cards = document.getElementById('catalogCards');
  const items = document.getElementById('parameterItems');
  const form = document.getElementById('addParameterForm');
  const loading = document.getElementById('loadingOverlay');
  form.noValidate = true;
  let pendingRequests = 0;
  let selectedCatalog = null;
  let allItems = [];
  let roleIds = [];
  try {
    const storedRoles = JSON.parse(sessionStorage.getItem('zinventory.roleIds') || '[]');
    roleIds = Array.isArray(storedRoles) ? storedRoles.map(Number).filter(Number.isInteger) : [];
  } catch (_) { /* La sesión se valida de nuevo en auth.js. */ }
  const assignedRoles = new Set(roleIds);
  const isAdmin = assignedRoles.has(1);
  const canManageState = isAdmin || assignedRoles.has(5);
  form.hidden = !canManageState;

  const catalogNames = {
    categorias: 'Categorías', marcas: 'Marcas', estilos: 'Estilos',
    tallas: 'Tallas', colores: 'Colores',
  };

  async function request(url, options = {}) {
    pendingRequests += 1;
    loading.classList.add('active');
    loading.setAttribute('aria-hidden', 'false');
    try {
      const response = await window.fetch(url, options);
      let body = {};
      try { body = await response.json(); } catch (_) { /* Respuesta vacía */ }
      if (!response.ok || body.ok === false) {
        const error = new Error(body.error || `La solicitud falló (${response.status})`);
        error.status = response.status;
        throw error;
      }
      return body;
    } finally {
      pendingRequests = Math.max(0, pendingRequests - 1);
      if (pendingRequests === 0) {
        loading.classList.remove('active');
        loading.setAttribute('aria-hidden', 'true');
      }
    }
  }

  function showError(error) {
    window.showToast(error?.status === 403
      ? 'No tienes permisos para esta operación.'
      : (error?.message || 'No se pudo completar la operación'), 'error');
  }

  async function loadCatalogs() {
    try {
      const catalogList = await request('/GetParametrizaciones');
      cards.replaceChildren();
      const supported = catalogList.filter(catalog => catalogNames[catalog.tabla]);
      if (!supported.length) {
        cards.textContent = 'No hay parametrizaciones activas.';
        return;
      }
      supported.forEach(catalog => {
        const card = document.createElement('button');
        card.type = 'button';
        card.className = 'parameter-card';
        const title = document.createElement('span');
        title.className = 'parameter-card-title';
        title.textContent = catalog.nombre || catalogNames[catalog.tabla];
        const action = document.createElement('span');
        action.className = 'parameter-card-open';
        action.textContent = 'Administrar opciones →';
        card.append(title, action);
        card.addEventListener('click', () => openCatalog(catalog));
        cards.appendChild(card);
      });
    } catch (error) {
      showError(error);
    }
  }

  async function openCatalog(catalog) {
    selectedCatalog = catalog;
    home.hidden = true;
    detail.hidden = false;
    document.getElementById('detailTitle').textContent = catalog.nombre || catalogNames[catalog.tabla];
    document.getElementById('detailDescription').textContent =
      'Activa o desactiva opciones, agrega nuevas o elimínalas del catálogo.';
    const isSize = catalog.tabla === 'tallas';
    const isBrand = catalog.tabla === 'marcas';
    const isStyle = catalog.tabla === 'estilos';
    document.getElementById('nameLabel').textContent = isSize ? 'Talla' : 'Nombre';
    document.getElementById('newParameterName').placeholder = isSize ? 'Escribe la talla' : 'Escribe el nombre';
    document.getElementById('categoryField').hidden = !(isSize || isBrand);
    document.getElementById('genderField').hidden = !isSize;
    document.getElementById('brandField').hidden = !isStyle;
    document.getElementById('brandSelect').required = false;
    document.getElementById('sizeFilters').hidden = !isSize;
    document.getElementById('sizeCategoryFilter').value = '';
    document.getElementById('sizeGenderFilter').value = '';
    document.getElementById('newParameterName').value = '';
    await Promise.all([loadDependencies(catalog.tabla), loadItems()]);
    document.getElementById('newParameterName').focus();
  }

  async function fillSelect(selectId, type, placeholder) {
    const select = document.getElementById(selectId);
    const dependencies = await request(`/GetDependenciasParametrizacion?tipo=${encodeURIComponent(type)}`);
    select.replaceChildren();
    const first = document.createElement('option');
    first.value = '';
    first.textContent = placeholder;
    select.appendChild(first);
    dependencies.forEach(item => {
      const option = document.createElement('option');
      option.value = item.id;
      option.textContent = item.nombre;
      select.appendChild(option);
    });
  }

  async function loadDependencies(table) {
    try {
      if (table === 'marcas' || table === 'tallas') {
        await fillSelect('categorySelect', 'categorias', 'Selecciona una categoría');
      }
      if (table === 'tallas') {
        await fillSelect('genderSelect', 'generos', 'Selecciona un género');
        await Promise.all([
          fillSelect('sizeCategoryFilter', 'categorias', 'Todas las categorías'),
          fillSelect('sizeGenderFilter', 'generos', 'Todos los géneros'),
        ]);
      }
      if (table === 'estilos') {
        await fillSelect('brandSelect', 'marcas', 'Selecciona una marca');
      }
    } catch (error) {
      showError(error);
    }
  }

  async function loadItems() {
    if (!selectedCatalog) return;
    try {
      const params = new URLSearchParams({ tabla: selectedCatalog.tabla });
      if (selectedCatalog.tabla === 'tallas') {
        const category = document.getElementById('sizeCategoryFilter').value;
        const gender = document.getElementById('sizeGenderFilter').value;
        if (category) params.set('idCategoria', category);
        if (gender) params.set('idGenero', gender);
      }
      allItems = await request(`/GetOpcionesParametrizacion?${params.toString()}`);
      renderItems();
    } catch (error) {
      showError(error);
    }
  }

  function renderItems() {
      const categoryFilter = document.getElementById('sizeCategoryFilter').value;
      const genderFilter = document.getElementById('sizeGenderFilter').value;
      const rows = selectedCatalog?.tabla === 'tallas'
        ? allItems.filter(item => (!categoryFilter || String(item.idCategoria) === categoryFilter)
          && (!genderFilter || String(item.idGenero) === genderFilter))
        : allItems;
      items.replaceChildren();
      document.getElementById('itemCount').textContent = `${rows.length} ${rows.length === 1 ? 'opción' : 'opciones'}`;
      document.getElementById('emptyParameters').hidden = rows.length > 0;
      const hasSizeFilter = selectedCatalog?.tabla === 'tallas'
        && (document.getElementById('sizeCategoryFilter').value || document.getElementById('sizeGenderFilter').value);
      document.getElementById('emptyParameters').textContent = hasSizeFilter
        ? 'No hay tallas que coincidan con esos filtros.'
        : 'No hay opciones en esta parametrización.';
      if (rows.length) {
        const header = document.createElement('div');
        header.className = 'parameter-table-header';
        const headers = selectedCatalog.tabla === 'estilos'
          ? ['ID', 'Nombre del estilo', 'Marca', 'Estado']
          : selectedCatalog.tabla === 'tallas'
            ? ['ID', 'Talla', 'Categoría', 'Género', 'Estado']
            : selectedCatalog.tabla === 'marcas'
              ? ['ID', 'Nombre', 'Categoría', 'Estado']
            : ['ID', 'Nombre', 'Estado'];
        if (isAdmin) headers.push('Acción');
        header.classList.toggle('has-brand-column', selectedCatalog.tabla === 'estilos');
        header.classList.toggle('has-size-columns', selectedCatalog.tabla === 'tallas');
        header.classList.toggle('has-category-column', selectedCatalog.tabla === 'marcas');
        header.classList.toggle('has-admin-actions', isAdmin);
        headers.forEach(text => {
          const cell = document.createElement('span');
          cell.textContent = text;
          header.appendChild(cell);
        });
        items.appendChild(header);
      }
      rows.forEach(renderItem);
  }

  function renderItem(item) {
    const row = document.createElement('div');
    row.className = `parameter-row${item.activo ? '' : ' is-inactive'}`;
    row.classList.toggle('has-brand-column', selectedCatalog.tabla === 'estilos');
    row.classList.toggle('has-size-columns', selectedCatalog.tabla === 'tallas');
    row.classList.toggle('has-category-column', selectedCatalog.tabla === 'marcas');
    row.classList.toggle('has-admin-actions', isAdmin);
    const id = document.createElement('span');
    id.className = 'parameter-id';
    id.textContent = item.id;
    id.setAttribute('aria-label', `ID ${item.id}`);
    const name = document.createElement('span');
    name.className = 'parameter-name';
    name.textContent = item.nombre;
    if (selectedCatalog.tabla === 'estilos') {
      const brand = document.createElement('span');
      brand.className = 'parameter-brand';
      brand.textContent = item.marca || 'Sin marca';
      row.appendChild(name);
      row.appendChild(brand);
    } else if (selectedCatalog.tabla === 'marcas') {
      const category = document.createElement('span');
      category.className = 'parameter-related';
      category.textContent = item.categoria || '—';
      row.append(name, category);
    } else if (selectedCatalog.tabla === 'tallas') {
      const category = document.createElement('span');
      category.className = 'parameter-related';
      category.textContent = item.categoria || '—';
      const gender = document.createElement('span');
      gender.className = 'parameter-related';
      gender.textContent = item.genero || '—';
      row.append(name, category, gender);
    } else {
      row.appendChild(name);
    }
    row.prepend(id);
    const label = document.createElement('label');
    label.className = 'parameter-status';
    const checkbox = document.createElement('input');
    checkbox.type = 'checkbox';
    checkbox.checked = item.activo;
    checkbox.disabled = !canManageState;
    checkbox.setAttribute('aria-label', `${item.activo ? 'Desactivar' : 'Activar'} ${item.nombre}`);
    const status = document.createElement('span');
    status.className = `parameter-status-text ${item.activo ? 'is-active' : 'is-inactive'}`;
    status.textContent = item.activo ? 'Activo' : 'Inactivo';
    checkbox.addEventListener('change', async () => {
      checkbox.disabled = true;
      try {
        await request('/UpdateEstadoParametrizacion', {
          method: 'POST', headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ tabla: selectedCatalog.tabla, id: item.id, activo: checkbox.checked }),
        });
        await loadItems();
      } catch (error) {
        checkbox.checked = !checkbox.checked;
        checkbox.disabled = false;
        showError(error);
      }
    });
    label.append(checkbox, status);
    const actions = document.createElement('div');
    actions.className = 'parameter-row-actions';
    if (isAdmin) {
      const editButton = document.createElement('button');
      editButton.type = 'button';
      editButton.className = 'parameter-edit';
      editButton.title = `Editar ${item.nombre}`;
      editButton.setAttribute('aria-label', `Editar ${item.nombre}`);
      editButton.innerHTML = '<span aria-hidden="true">✎</span>';
      editButton.addEventListener('click', () => editItem(item, row));
      actions.appendChild(editButton);

      const deleteButton = document.createElement('button');
      deleteButton.type = 'button';
      deleteButton.className = 'parameter-delete';
      deleteButton.textContent = 'Eliminar';
      deleteButton.addEventListener('click', async () => {
      const confirmed = await window.showConfirm(
        `¿Eliminar “${item.nombre}”? El elemento quedará inactivo y se conservará en el sistema.`);
      if (!confirmed) return;
      deleteButton.disabled = true;
      try {
        await request('/DeleteOpcionParametrizacion', {
          method: 'POST', headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ tabla: selectedCatalog.tabla, id: item.id }),
        });
        window.showToast('Elemento desactivado', 'success');
        await loadItems();
      } catch (error) {
        deleteButton.disabled = false;
        showError(error);
      }
      });
      actions.appendChild(deleteButton);
    }
    row.append(label, actions);
    items.appendChild(row);
  }

  function editItem(item, row) {
    row.replaceChildren();
    const id = document.createElement('span');
    id.className = 'parameter-id';
    id.textContent = item.id;
    id.setAttribute('aria-label', `ID ${item.id}`);
    row.appendChild(id);
    const nameInput = document.createElement('input');
    nameInput.className = 'parameter-edit-input';
    nameInput.value = item.nombre;
    nameInput.maxLength = 120;
    nameInput.setAttribute('aria-label', `Nombre de ${item.nombre}`);
    row.appendChild(nameInput);

    const table = selectedCatalog.tabla;
    const selects = [];
    const addRelatedSelect = (sourceId, value, label) => {
      const select = document.getElementById(sourceId).cloneNode(true);
      select.id = '';
      select.className = 'parameter-edit-select';
      select.setAttribute('aria-label', label);
      select.value = String(value ?? '');
      row.appendChild(select);
      selects.push(select);
    };
    if (table === 'marcas') addRelatedSelect('categorySelect', item.idCategoria, 'Categoría');
    if (table === 'tallas') {
      addRelatedSelect('categorySelect', item.idCategoria, 'Categoría');
      addRelatedSelect('genderSelect', item.idGenero, 'Género');
    }
    if (table === 'estilos') addRelatedSelect('brandSelect', item.idMarca, 'Marca');

    const statusPlaceholder = document.createElement('span');
    statusPlaceholder.className = 'parameter-edit-status-placeholder';
    row.appendChild(statusPlaceholder);
    const actions = document.createElement('div');
    actions.className = 'parameter-row-actions';
    const save = document.createElement('button');
    save.type = 'button';
    save.className = 'parameter-edit-save';
    save.textContent = 'Guardar';
    const cancel = document.createElement('button');
    cancel.type = 'button';
    cancel.className = 'parameter-edit-cancel';
    cancel.textContent = 'Cancelar';
    save.addEventListener('click', async () => {
      const name = nameInput.value.trim();
      if (!name) {
        window.showToast('Escribe un nombre antes de guardar.', 'error');
        nameInput.focus();
        return;
      }
      if (selects.some(select => !select.value)) {
        window.showToast('Completa los datos relacionados.', 'error');
        return;
      }
      const body = { tabla: table, id: item.id, nombre: name };
      if (table === 'marcas') body.idCategoria = selects[0].value;
      if (table === 'tallas') {
        body.idCategoria = selects[0].value;
        body.idGenero = selects[1].value;
      }
      if (table === 'estilos') body.idMarca = selects[0].value;
      save.disabled = true;
      try {
        await request('/UpdateOpcionParametrizacion', {
          method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body),
        });
        window.showToast('Elemento actualizado', 'success');
        await loadItems();
      } catch (error) {
        save.disabled = false;
        showError(error);
      }
    });
    cancel.addEventListener('click', loadItems);
    actions.append(save, cancel);
    row.appendChild(actions);
    nameInput.focus();
    nameInput.select();
  }

  form.addEventListener('submit', async event => {
    event.preventDefault();
    if (!selectedCatalog) return;
    const nameInput = document.getElementById('newParameterName');
    const name = nameInput.value.trim();
    if (!name) {
      window.showToast('Escribe un nombre antes de agregar.', 'error');
      nameInput.focus();
      return;
    }
    if (name.length > 120) {
      window.showToast('El nombre no puede superar 120 caracteres.', 'error');
      nameInput.focus();
      return;
    }
    const body = {
      tabla: selectedCatalog.tabla,
      nombre: name,
    };
    if (selectedCatalog.tabla === 'marcas' || selectedCatalog.tabla === 'tallas') {
      body.idCategoria = document.getElementById('categorySelect').value;
      if (!body.idCategoria) {
        window.showToast('Selecciona una categoría.', 'error');
        document.getElementById('categorySelect').focus();
        return;
      }
    }
    if (selectedCatalog.tabla === 'tallas') {
      body.idGenero = document.getElementById('genderSelect').value;
      if (!body.idGenero) {
        window.showToast('Selecciona un género.', 'error');
        document.getElementById('genderSelect').focus();
        return;
      }
    }
    if (selectedCatalog.tabla === 'estilos') {
      body.idMarca = document.getElementById('brandSelect').value;
      if (!body.idMarca) {
        window.showToast('Selecciona una marca.', 'error');
        document.getElementById('brandSelect').focus();
        return;
      }
    }
    const submit = form.querySelector('button[type="submit"]');
    submit.disabled = true;
    try {
      await request('/AddOpcionParametrizacion', {
        method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body),
      });
      document.getElementById('newParameterName').value = '';
      window.showToast('Elemento agregado', 'success');
      await loadItems();
      document.getElementById('newParameterName').focus();
    } catch (error) {
      showError(error);
    } finally {
      submit.disabled = false;
    }
  });

  document.getElementById('backToCatalogs').addEventListener('click', () => {
    selectedCatalog = null;
    detail.hidden = true;
    home.hidden = false;
    loadCatalogs();
  });

  document.getElementById('sizeCategoryFilter').addEventListener('change', loadItems);
  document.getElementById('sizeGenderFilter').addEventListener('change', loadItems);

  loadCatalogs();
})();
