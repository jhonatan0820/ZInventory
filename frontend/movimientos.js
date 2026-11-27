(() => {
  'use strict';

  const apiBase = typeof window.API_BASE === 'string' ? window.API_BASE.replace(/\/$/, '') : '';
  const state = { page: 0, pageSize: 10, type: 'TODOS', data: null, request: 0, range: '6m' };
  const $ = selector => document.querySelector(selector);
  const currency = new Intl.NumberFormat('es-CO', { style: 'currency', currency: 'COP', maximumFractionDigits: 0 });
  const number = new Intl.NumberFormat('es-CO');
  const dateInput = $('#desde');
  const toInput = $('#hasta');
  const searchInput = $('#producto');
  const brandSelect = $('#marca');
  const monthFormatter = new Intl.DateTimeFormat('es-CO', { month: 'long', year: 'numeric' });
  const longDateFormatter = new Intl.DateTimeFormat('es-CO', { day: 'numeric', month: 'short', year: 'numeric' });

  function setLoading(active) {
    const overlay = $('#loadingOverlay');
    overlay.classList.toggle('active', active);
    overlay.setAttribute('aria-hidden', String(!active));
  }

  function setStatus(message, error = false) {
    const status = $('#movementsStatus');
    status.textContent = message;
    status.classList.toggle('is-error', error);
    status.hidden = !message;
  }

  function dateForInput(date) {
    const local = new Date(date.getTime() - date.getTimezoneOffset() * 60000);
    return local.toISOString().slice(0, 10);
  }

  function paramsFor(page = state.page) {
    const params = new URLSearchParams({
      desde: dateInput.value,
      hasta: toInput.value,
      tipo: state.type,
      pagina: String(page),
      tamanio: String(state.pageSize)
    });
    if (searchInput.value.trim()) params.set('producto', searchInput.value.trim());
    if (brandSelect.value) params.set('marca', brandSelect.value);
    return params;
  }

  async function loadBrands() {
    try {
      const response = await fetch(`${apiBase}/GetMarcas`, { method: 'GET', headers: { Accept: 'application/json' } });
      const brands = await response.json();
      if (!response.ok || !Array.isArray(brands)) throw new Error('No se pudo cargar la lista de marcas.');
      brands.forEach(item => {
        const name = String(item.nombre || '').trim();
        if (!name) return;
        const option = document.createElement('option');
        option.value = name;
        option.textContent = name;
        brandSelect.append(option);
      });
    } catch (error) {
      console.error('Error cargando marcas:', error);
      brandSelect.disabled = true;
      brandSelect.title = 'No fue posible cargar las marcas';
    }
  }

  async function getPage(page = state.page) {
    const response = await fetch(`${apiBase}/MovimientosInventario?${paramsFor(page)}`, {
      method: 'GET', headers: { Accept: 'application/json' }
    });
    const payload = await response.json().catch(() => ({}));
    if (!response.ok) throw new Error(payload.message || payload.error || `No se pudo consultar (HTTP ${response.status}).`);
    return payload;
  }

  function valueOf(obj, key) {
    return obj?.[key] ?? obj?.[key.toUpperCase()] ?? obj?.[key.toLowerCase()] ?? 0;
  }

  function renderSummary(summary = {}) {
    $('#totalVentas').textContent = currency.format(Number(valueOf(summary, 'total_ventas')) || 0);
    $('#cantidadVentas').textContent = `${number.format(Number(valueOf(summary, 'ventas')) || 0)} movimientos registrados`;
    $('#totalCompras').textContent = currency.format(Number(valueOf(summary, 'total_compras')) || 0);
    $('#cantidadCompras').textContent = `${number.format(Number(valueOf(summary, 'compras')) || 0)} entradas registradas`;
    $('#unidadesVendidas').textContent = number.format(Number(valueOf(summary, 'unidades_vendidas')) || 0);
    $('#utilidadEstimada').textContent = currency.format(Number(valueOf(summary, 'utilidad_estimada')) || 0);
  }

  function renderChart(months = []) {
    const chart = $('#trendChart');
    const tooltip = $('#chartTooltip');
    tooltip.hidden = true;
    chart.replaceChildren();
    if (!months.length) {
      const empty = document.createElement('p');
      empty.className = 'chart-empty';
      empty.textContent = 'No hay movimientos para graficar en este periodo.';
      chart.append(empty);
      return;
    }
    chart.style.setProperty('--month-count', months.length);
    const max = Math.max(1, ...months.flatMap(item => [Number(item.ventas) || 0, Number(item.compras) || 0]));
    months.forEach(item => {
      const group = document.createElement('div');
      group.className = 'chart-month';
      const [year, month] = String(item.periodo || '').split('-').map(Number);
      const monthDate = year && month ? new Date(year, month - 1, 1) : null;
      const monthLabel = monthDate ? monthFormatter.format(monthDate) : String(item.periodo || 'Periodo');
      const bars = document.createElement('div');
      bars.className = 'chart-bars';
      [['ventas', 'sales-bar', 'Ventas'], ['compras', 'purchases-bar', 'Compras estimadas']].forEach(([key, className, label]) => {
        const bar = document.createElement('span');
        const amount = Number(item[key]) || 0;
        bar.className = `chart-bar ${className}`;
        bar.style.height = `${Math.max(amount > 0 ? 3 : 0, amount / max * 100)}%`;
        bar.tabIndex = 0;
        bar.setAttribute('role', 'img');
        bar.setAttribute('aria-describedby', 'chartTooltip');
        bar.setAttribute('aria-label', `${label} en ${monthLabel}: ${currency.format(amount)}.`);
        bar.addEventListener('pointerenter', () => showChartTooltip(item, key, bar, monthLabel, label));
        bar.addEventListener('pointerleave', () => { if (document.activeElement !== bar) tooltip.hidden = true; });
        bar.addEventListener('focus', () => showChartTooltip(item, key, bar, monthLabel, label));
        bar.addEventListener('blur', () => { tooltip.hidden = true; });
        bar.addEventListener('keydown', event => {
          if (event.key === 'Escape') { tooltip.hidden = true; bar.blur(); }
        });
        bars.append(bar);
      });
      const caption = document.createElement('span');
      caption.className = 'chart-month-label';
      caption.textContent = monthDate
        ? new Intl.DateTimeFormat('es-CO', { month: 'short', year: '2-digit' }).format(monthDate)
        : String(item.periodo || '');
      caption.title = monthLabel;
      group.append(bars, caption);
      chart.append(group);
    });
  }

  function showChartTooltip(item, activeKey, anchor, monthLabel, seriesLabel) {
    const tooltip = $('#chartTooltip');
    tooltip.replaceChildren();
    const title = document.createElement('strong');
    title.className = 'chart-tooltip-title';
    title.textContent = monthLabel;
    tooltip.append(title);
    const line = document.createElement('div');
    line.className = 'chart-tooltip-line';
    const name = document.createElement('span');
    const dot = document.createElement('i');
    dot.className = `tooltip-key ${activeKey === 'compras' ? 'purchases' : ''}`;
    name.append(dot, document.createTextNode(seriesLabel));
    const value = document.createElement('strong');
    value.textContent = currency.format(Number(item[activeKey]) || 0);
    line.append(name, value);
    tooltip.append(line);
    tooltip.hidden = false;
    const rect = anchor.getBoundingClientRect();
    const tipRect = tooltip.getBoundingClientRect();
    const left = Math.max(8, Math.min(window.innerWidth - tipRect.width - 8, rect.left + rect.width / 2 - tipRect.width / 2));
    const top = rect.top > tipRect.height + 14 ? rect.top - tipRect.height - 10 : Math.min(window.innerHeight - tipRect.height - 8, rect.bottom + 10);
    tooltip.style.left = `${left}px`;
    tooltip.style.top = `${Math.max(8, top)}px`;
  }

  function renderProducts(products = []) {
    const body = $('#productRows');
    body.replaceChildren();
    $('#emptyProducts').hidden = products.length > 0;
    $('#productCount').textContent = `${products.length} ${products.length === 1 ? 'producto' : 'productos'}`;
    products.forEach(product => {
      const row = document.createElement('tr');
      const nameCell = addCell(row, '', 'movement-product', 'Producto');
      const name = document.createElement('button');
      name.type = 'button';
      name.className = 'product-drilldown';
      name.textContent = product.producto || 'Producto eliminado';
      name.title = `Filtrar movimientos de ${product.producto || 'este producto'}`;
      name.addEventListener('click', () => {
        searchInput.value = product.producto || '';
        state.page = 0;
        load();
        $('#historyHeading').scrollIntoView({ behavior: 'smooth', block: 'start' });
      });
      nameCell.append(name);
      addCell(row, product.marca || 'Sin marca', '', 'Marca');
      addCell(row, number.format(Number(product.unidades_vendidas) || 0), 'numeric-cell', 'Unidades vendidas');
      addCell(row, currency.format(Number(product.total_ventas) || 0), 'numeric-cell strong-cell', 'Ventas');
      addCell(row, number.format(Number(product.unidades_compradas) || 0), 'numeric-cell', 'Unidades compradas');
      addCell(row, currency.format(Number(product.total_compras) || 0), 'numeric-cell', 'Compras estimadas');
      body.append(row);
    });
  }

  function addCell(row, text, className = '', label = '') {
    const cell = document.createElement('td');
    if (className) cell.className = className;
    if (label) cell.dataset.label = label;
    cell.textContent = text;
    row.append(cell);
    return cell;
  }

  function renderRows(movements = []) {
    const body = $('#movementRows');
    body.replaceChildren();
    $('#emptyMovements').hidden = movements.length > 0;
    movements.forEach(item => {
      const row = document.createElement('tr');
      const date = item.fecha ? new Date(String(item.fecha).replace(' ', 'T')) : null;
      addCell(row, date && !Number.isNaN(date.getTime())
        ? new Intl.DateTimeFormat('es-CO', { dateStyle: 'medium', timeStyle: 'short' }).format(date)
        : '—', 'movement-date', 'Fecha');
      const typeCell = addCell(row, item.tipo === 'SALIDA' ? 'Venta' : 'Compra', 'movement-type', 'Tipo');
      typeCell.dataset.type = item.tipo || '';
      const productCell = addCell(row, '', 'movement-product', 'Producto / presentación');
      const productName = document.createElement('strong');
      productName.textContent = item.producto || 'Producto eliminado';
      const presentation = document.createElement('small');
      presentation.textContent = [item.color, item.talla ? `Talla ${item.talla}` : null, `Var. ${item.id_variante ?? '—'}`].filter(Boolean).join(' · ');
      productCell.append(productName, presentation);
      addCell(row, item.marca || 'Sin marca', '', 'Marca');
      addCell(row, number.format(Number(item.cantidad) || 0), 'numeric-cell', 'Cantidad');
      addCell(row, currency.format(Number(item.precio_unitario) || 0), 'numeric-cell', 'Precio unitario');
      addCell(row, currency.format(Number(item.total) || 0), 'numeric-cell strong-cell', 'Total');
      addCell(row, item.utilidad_estimada == null ? '—' : currency.format(Number(item.utilidad_estimada) || 0), 'numeric-cell', 'Utilidad estimada');
      addCell(row, number.format(Number(item.stock_nuevo) || 0), 'numeric-cell', 'Stock final');
      body.append(row);
    });
  }

  function render(data, markUpdated = true) {
    state.data = data;
    renderSummary(data.resumen);
    renderChart(data.porMes || []);
    renderProducts(data.porProducto || []);
    renderRows(data.movimientos || []);
    $('#trendSubtitle').textContent = `${longDateFormatter.format(new Date(`${data.desde}T12:00:00`))} — ${longDateFormatter.format(new Date(`${data.hasta}T12:00:00`))}`;
    if (markUpdated) {
      $('#lastUpdated').textContent = `Actualizado ${new Intl.DateTimeFormat('es-CO', { hour: '2-digit', minute: '2-digit' }).format(new Date())}`;
    }
    const total = Number(data.total) || 0;
    const pages = Number(data.totalPaginas) || 0;
    const current = pages ? Number(data.pagina) + 1 : 0;
    $('#resultCount').textContent = `${number.format(total)} ${total === 1 ? 'movimiento' : 'movimientos'} encontrados`;
    const start = total ? (current - 1) * state.pageSize + 1 : 0;
    const end = Math.min(current * state.pageSize, total);
    $('#pageLabel').textContent = pages
      ? `Página ${number.format(current)} de ${number.format(pages)} · ${number.format(start)}–${number.format(end)} de ${number.format(total)}`
      : 'Sin resultados';
    $('#btnFirst').disabled = !pages || current <= 1;
    $('#btnPrevious').disabled = !pages || current <= 1;
    $('#btnNext').disabled = !pages || current >= pages;
    $('#btnLast').disabled = !pages || current >= pages;
    renderPageNumbers(current, pages);
  }

  function renderPageNumbers(current, pages) {
    const container = $('#pageNumbers');
    container.replaceChildren();
    if (!pages) return;
    const addButton = (page, label = String(page)) => {
      const button = document.createElement('button');
      button.type = 'button';
      button.className = 'btn btn-secondary page-number';
      button.textContent = label;
      button.setAttribute('aria-label', `Ir a la página ${page}`);
      if (page === current) {
        button.classList.add('is-current');
        button.setAttribute('aria-current', 'page');
      }
      button.addEventListener('click', () => goToPage(page - 1));
      container.append(button);
    };
    const visibleCount = window.matchMedia('(max-width: 480px)').matches ? 3 : 5;
    const start = Math.max(1, Math.min(current - Math.floor(visibleCount / 2), pages - visibleCount + 1));
    const end = Math.min(pages, start + visibleCount - 1);
    if (start > 1) {
      addButton(1);
      if (start > 2) container.append(Object.assign(document.createElement('span'), { className: 'page-ellipsis', textContent: '…' }));
    }
    for (let page = start; page <= end; page += 1) addButton(page);
    if (end < pages) {
      if (end < pages - 1) container.append(Object.assign(document.createElement('span'), { className: 'page-ellipsis', textContent: '…' }));
      addButton(pages);
    }
  }

  function goToPage(page) {
    const totalPages = Number(state.data?.totalPaginas) || 0;
    state.page = Math.max(0, Math.min(page, Math.max(0, totalPages - 1)));
    load();
  }

  async function load() {
    if (!validRange()) return;
    const requestId = ++state.request;
    setLoading(true);
    setStatus('');
    try {
      const data = await getPage(state.page);
      if (requestId !== state.request) return;
      state.page = Number(data.pagina) || 0;
      render(data);
    } catch (error) {
      if (requestId !== state.request) return;
      setStatus(error.message || 'Ocurrió un error consultando los movimientos.', true);
      render({ resumen: {}, porMes: [], porProducto: [], movimientos: [], total: 0, pagina: 0, totalPaginas: 0,
        desde: dateInput.value, hasta: toInput.value }, false);
      $('#lastUpdated').textContent = 'No se pudo actualizar';
      $('#resultCount').textContent = 'No fue posible cargar los movimientos';
    } finally {
      if (requestId === state.request) setLoading(false);
    }
  }

  async function exportExcel() {
    if (!validRange()) return;
    const button = $('#btnExportar');
    button.disabled = true;
    $('#btnExportarCompact').disabled = true;
    setStatus('Preparando el archivo de Excel…');
    try {
      const first = await getPage(0);
      const all = [...(first.movimientos || [])];
      const pages = Number(first.totalPaginas) || 0;
      for (let page = 1; page < pages; page += 1) {
        const next = await getPage(page);
        all.push(...(next.movimientos || []));
      }
      const columns = ['Fecha', 'Tipo', 'Producto', 'Marca', 'Color', 'Talla', 'Variante', 'Cantidad', 'Precio unitario', 'Total', 'Utilidad estimada', 'Stock anterior', 'Stock final'];
      const rows = all.map(item => [item.fecha, item.tipo === 'SALIDA' ? 'Venta' : 'Compra', item.producto, item.marca,
        item.color, item.talla, item.id_variante, Number(item.cantidad), Number(item.precio_unitario), Number(item.total),
        item.utilidad_estimada == null ? '' : Number(item.utilidad_estimada), Number(item.stock_anterior), Number(item.stock_nuevo)]);
      window.exportToExcel({ fileName: `ventas-compras-${dateInput.value}-${toInput.value}.xlsx`, sheetName: 'Movimientos', columns, rows });
      setStatus(`${number.format(all.length)} movimientos exportados a Excel.`);
    } catch (error) {
      setStatus(error.message || 'No se pudo generar el archivo de Excel.', true);
    } finally {
      button.disabled = false;
      $('#btnExportarCompact').disabled = false;
    }
  }

  $('#btnFiltrar').addEventListener('click', () => {
    state.page = 0;
    load();
  });
  searchInput.addEventListener('keydown', event => {
    if (event.key === 'Enter') { state.page = 0; load(); }
  });
  document.querySelectorAll('.movement-tab').forEach(tab => tab.addEventListener('click', () => {
    state.type = tab.dataset.type;
    state.page = 0;
    document.querySelectorAll('.movement-tab').forEach(item => {
      const active = item === tab;
      item.classList.toggle('is-active', active);
      item.setAttribute('aria-selected', String(active));
    });
    load();
  }));
  $('#btnFirst').addEventListener('click', () => goToPage(0));
  $('#btnPrevious').addEventListener('click', () => goToPage(state.page - 1));
  $('#btnNext').addEventListener('click', () => goToPage(state.page + 1));
  $('#btnLast').addEventListener('click', () => goToPage((Number(state.data?.totalPaginas) || 1) - 1));
  $('#pageSizeSelect').addEventListener('change', event => {
    state.pageSize = Number(event.target.value) || 10;
    state.page = 0;
    load();
  });
  $('#btnExportar').addEventListener('click', exportExcel);
  $('#btnExportarCompact').addEventListener('click', exportExcel);
  brandSelect.addEventListener('change', () => { state.page = 0; load(); });

  function setDate(input, date) {
    input.value = dateForInput(date);
    updateDateLabel(input);
  }

  function updateDateLabel(input) {
    const value = input.value ? new Date(`${input.value}T12:00:00`) : null;
    const label = document.getElementById(`${input.id}Text`);
    if (label) label.textContent = value && !Number.isNaN(value.getTime()) ? longDateFormatter.format(value) : 'Seleccionar fecha';
  }

  function setRangeActive(range) {
    state.range = range;
    document.querySelectorAll('.range-chip').forEach(chip => chip.classList.toggle('is-active', chip.dataset.range === range));
  }

  function validRange() {
    if (!dateInput.value || !toInput.value) {
      setStatus('Selecciona una fecha inicial y una fecha final.', true);
      return false;
    }
    if (dateInput.value > toInput.value) {
      setStatus('La fecha inicial debe ser anterior o igual a la fecha final.', true);
      return false;
    }
    const start = new Date(`${dateInput.value}T12:00:00`);
    const end = new Date(`${toInput.value}T12:00:00`);
    if (start.setFullYear(start.getFullYear() + 2) < end.getTime()) {
      setStatus('El periodo no puede superar dos años.', true);
      return false;
    }
    return true;
  }

  function closeCalendars(returnFocus = false) {
    document.querySelectorAll('.calendar-picker').forEach(picker => {
      const popover = picker.querySelector('.calendar-popover');
      const trigger = picker.querySelector('.date-trigger');
      if (!popover.hidden) {
        popover.hidden = true;
        trigger.setAttribute('aria-expanded', 'false');
        if (returnFocus) trigger.focus();
      }
    });
  }

  function renderCalendar(picker) {
    const cursor = picker.calendarCursor;
    const popover = picker.querySelector('.calendar-popover');
    popover.querySelector('.calendar-month').textContent = monthFormatter.format(cursor);
    const grid = popover.querySelector('.calendar-days');
    grid.replaceChildren();
    const year = cursor.getFullYear();
    const month = cursor.getMonth();
    const firstOffset = (new Date(year, month, 1).getDay() + 6) % 7;
    const dayCount = new Date(year, month + 1, 0).getDate();
    for (let i = 0; i < firstOffset; i += 1) {
      const blank = document.createElement('span');
      blank.className = 'calendar-blank';
      blank.setAttribute('aria-hidden', 'true');
      grid.append(blank);
    }
    const todayValue = dateForInput(new Date());
    for (let day = 1; day <= dayCount; day += 1) {
      const button = document.createElement('button');
      const value = `${year}-${String(month + 1).padStart(2, '0')}-${String(day).padStart(2, '0')}`;
      button.type = 'button';
      button.className = 'calendar-day';
      button.textContent = String(day);
      button.dataset.date = value;
      button.setAttribute('aria-label', new Intl.DateTimeFormat('es-CO', { dateStyle: 'full' }).format(new Date(year, month, day, 12)));
      if (value === inputFor(picker).value) {
        button.classList.add('is-selected');
        button.setAttribute('aria-pressed', 'true');
      } else {
        button.setAttribute('aria-pressed', 'false');
      }
      if (value === todayValue) button.classList.add('is-today');
      button.addEventListener('click', () => selectCalendarDate(picker, value));
      grid.append(button);
    }
  }

  function inputFor(picker) {
    return document.getElementById(picker.dataset.for);
  }

  function selectCalendarDate(picker, value) {
    const input = inputFor(picker);
    input.value = value;
    updateDateLabel(input);
    setRangeActive('custom');
    closeCalendars(true);
  }

  document.querySelectorAll('.calendar-picker').forEach(picker => {
    const input = inputFor(picker);
    const trigger = picker.querySelector('.date-trigger');
    const popover = picker.querySelector('.calendar-popover');
    trigger.addEventListener('click', () => {
      const shouldOpen = popover.hidden;
      closeCalendars();
      if (!shouldOpen) return;
      const selected = input.value ? new Date(`${input.value}T12:00:00`) : new Date();
      picker.calendarCursor = new Date(selected.getFullYear(), selected.getMonth(), 1);
      renderCalendar(picker);
      popover.hidden = false;
      trigger.setAttribute('aria-expanded', 'true');
    });
    popover.querySelectorAll('.calendar-step').forEach(button => button.addEventListener('click', () => {
      picker.calendarCursor.setMonth(picker.calendarCursor.getMonth() + Number(button.dataset.step));
      renderCalendar(picker);
    }));
    popover.querySelector('.calendar-today').addEventListener('click', () => selectCalendarDate(picker, dateForInput(new Date())));
    popover.querySelector('.calendar-close').addEventListener('click', () => closeCalendars(true));
    updateDateLabel(input);
  });

  document.querySelectorAll('.range-chip').forEach(chip => chip.addEventListener('click', () => {
    const today = new Date();
    let start;
    switch (chip.dataset.range) {
      case '30': start = new Date(today.getFullYear(), today.getMonth(), today.getDate() - 29); break;
      case '90': start = new Date(today.getFullYear(), today.getMonth(), today.getDate()); start.setMonth(start.getMonth() - 3); break;
      case 'year': start = new Date(today.getFullYear(), 0, 1); break;
      default: start = new Date(today.getFullYear(), today.getMonth() - 5, 1);
    }
    setDate(dateInput, start);
    setDate(toInput, today);
    setRangeActive(chip.dataset.range);
    closeCalendars();
    state.page = 0;
    load();
  }));

  $('#btnResetFilters').addEventListener('click', () => {
    const today = new Date();
    setDate(dateInput, new Date(today.getFullYear(), today.getMonth() - 5, 1));
    setDate(toInput, today);
    searchInput.value = '';
    brandSelect.value = '';
    state.type = 'TODOS';
    state.page = 0;
    setRangeActive('6m');
    document.querySelectorAll('.movement-tab').forEach(tab => {
      const active = tab.dataset.type === 'TODOS';
      tab.classList.toggle('is-active', active);
      tab.setAttribute('aria-selected', String(active));
    });
    closeCalendars();
    load();
  });

  dateInput.addEventListener('change', () => { updateDateLabel(dateInput); setRangeActive('custom'); });
  toInput.addEventListener('change', () => { updateDateLabel(toInput); setRangeActive('custom'); });
  document.addEventListener('pointerdown', event => {
    if (!event.target.closest('.calendar-picker')) closeCalendars();
  });
  document.addEventListener('keydown', event => {
    if (event.key === 'Escape') closeCalendars(true);
  });

  const today = new Date();
  const start = new Date(today.getFullYear(), today.getMonth() - 5, 1);
  setDate(dateInput, start);
  setDate(toInput, today);
  loadBrands();
  load();
})();
