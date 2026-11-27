  /* =====================================================
    VARIABLES GLOBALES
  ===================================================== */
  const ENDPOINT =
    '/InformationGeneral';

  let categoriaSeleccionada = null;
  let generoSeleccionado = null;
  let hintTallaTimer = null;

  let columnas = [];
  let filas = [];
  let filasFiltradas = [];
  const marcasPorIdProducto = new Map();
  const marcasPorNombreProducto = new Map();
  let marcasProductoPromise = Promise.resolve();

  /* =====================================================
    DOM READY
  ===================================================== */
  document.addEventListener('DOMContentLoaded', () => {
    cargarFiltroGenero();
    cargarFiltrosBase();
    configurarHeaderMovil();
    configurarAvisoTallaMovil();

    document.getElementById('btnGenerar')
      .addEventListener('click', generarReporte);

    document.getElementById('filtroCategoria')
      .addEventListener('change', e => {
        categoriaSeleccionada = e.target.value || null;
        intentarCargarTallas();
      });

    document.getElementById('filtroGenero')
      .addEventListener('change', e => {
        generoSeleccionado = e.target.value || null;
        intentarCargarTallas();
      });

    document.getElementById('btnDescargar')
      .addEventListener('click', descargarExcel);

    document.getElementById('filtroMarca')
      .addEventListener('change', aplicarFiltroMarca);
  });

  function configurarAvisoTallaMovil() {
    const tallaSelect = document.getElementById('filtroTalla');
    const tallaContainer = document.querySelector('.filtro-talla');
    const hint = document.getElementById('hintTalla');
    if (!tallaSelect || !tallaContainer || !hint) return;

    tallaContainer.addEventListener('click', () => {
      if (!tallaSelect.disabled) return;

      hint.textContent = 'Primero elige categoría y género para habilitar este filtro.';
      hint.classList.remove('is-ready', 'is-hidden');
      hint.classList.add('is-waiting');

      if (hintTallaTimer) clearTimeout(hintTallaTimer);
      hintTallaTimer = setTimeout(() => {
        hint.classList.add('is-hidden');
      }, 3000);
    });
  }

  function configurarHeaderMovil() {
    const header = document.querySelector('header');
    if (!header) return;
    header.classList.remove('header-hidden');

    const mobileQuery = window.matchMedia('(max-width: 768px)');
    let lastY = window.scrollY || 0;
    const showNearTop = 96;
    const hideAfter = 140;

    const onScroll = () => {
      if (!mobileQuery.matches) {
        header.classList.remove('header-hidden');
        lastY = window.scrollY || 0;
        return;
      }

      const currentY = window.scrollY || 0;
      const delta = currentY - lastY;

      if (currentY <= showNearTop) {
        header.classList.remove('header-hidden');
      } else if (delta > 6 && currentY > hideAfter) {
        header.classList.add('header-hidden');
      }

      lastY = currentY;
    };

    window.addEventListener('scroll', onScroll, { passive: true });
    mobileQuery.addEventListener('change', onScroll);
    onScroll();
  }

  /* =====================================================
    FILTROS BASE
  ===================================================== */
  async function cargarFiltrosBase() {
    cargarSelect(
      '/GetCategorias',
      'filtroCategoria',
      'id_categoria',
      'nombre'
    );

    cargarFiltroProductos();
    cargarSelect('/GetMarcas', 'filtroMarca', 'nombre', 'nombre');
    cargarFiltroEstilos();
  }

  async function cargarFiltroGenero() {
    try {
      const res = await fetch(
        '/GetGeneros',
        { credentials: 'include' }
      );
      const data = await res.json();

      const select = document.getElementById('filtroGenero');
      select.innerHTML = '<option value="">Ninguno</option>';

      data.forEach(g => {
        const opt = document.createElement('option');
        opt.value = g.id_genero;
        opt.textContent = g.nombre;
        select.appendChild(opt);
      });
    } catch (e) {
      console.error('Error cargando géneros', e);
    }
  }

  async function cargarFiltroProductos() {
    marcasProductoPromise = fetch('/GetProductos', {
      credentials: 'include'
    })
      .then(r => {
        if (!r.ok) throw new Error('No se pudo cargar el catálogo de productos.');
        return r.json();
      })
      .then(data => {
        const select = document.getElementById('filtroProducto');
        select.innerHTML = '<option value="">Todos</option>';
        const nombresUsados = new Set();

        data.forEach(p => {
          const nombreProducto = String(p.nomproducto || '').trim();
          const nombreNormalizado = normalizarFiltro(nombreProducto);
          const marca = String(p.marca || '').trim();
          if (p.id_producto != null && marca) marcasPorIdProducto.set(String(p.id_producto), marca);
          if (nombreNormalizado && marca) {
            if (!marcasPorNombreProducto.has(nombreNormalizado)) marcasPorNombreProducto.set(nombreNormalizado, new Set());
            marcasPorNombreProducto.get(nombreNormalizado).add(marca);
          }

          if (nombresUsados.has(nombreNormalizado)) return;
          if (!nombreNormalizado) return;
          nombresUsados.add(nombreNormalizado);
          const opt = document.createElement('option');
          opt.value = nombreProducto;
          opt.textContent = capitalizar(nombreProducto);
          select.appendChild(opt);
        });
      })
      .catch(err => console.error("Error al cargar productos:", err));
    return marcasProductoPromise;
  }


  async function cargarFiltroEstilos() {
    const res = await fetch(
      '/GetEstilosUnicos',
      { credentials: 'include' }
    );

    const data = await res.json();
    const select = document.getElementById('filtroEstilo');

    select.innerHTML = '<option value="">Todos</option>';

    data.forEach(e => {
      const opt = document.createElement('option');
      opt.value = e.nombre; // texto
      opt.textContent = capitalizar(e.nombre);
      select.appendChild(opt);
    });
  }

  /* =====================================================
    TALLAS DEPENDIENTES
  ===================================================== */
  function intentarCargarTallas() {
    const select = document.getElementById('filtroTalla');
    const hint = document.getElementById('hintTalla');
    select.disabled = true;
    select.innerHTML =
      '<option value="">Talla</option>';

    if (!categoriaSeleccionada || !generoSeleccionado) {
      if (hint) {
        hint.textContent = 'Primero elige categoría y género para habilitar este filtro.';
        hint.classList.remove('is-ready');
        hint.classList.add('is-waiting');
        hint.classList.add('is-hidden');
      }
      return;
    }

    if (hint) {
      hint.textContent = 'Cargando tallas disponibles...';
      hint.classList.remove('is-ready');
      hint.classList.add('is-waiting');
      hint.classList.remove('is-hidden');
    }

    cargarTallasPorCategoriaGenero(
      categoriaSeleccionada,
      generoSeleccionado
    );
  }

  async function cargarTallasPorCategoriaGenero(idCategoria, idGenero) {
    const select = document.getElementById('filtroTalla');
    const hint = document.getElementById('hintTalla');
    select.innerHTML = '<option value="">Cargando tallas…</option>';

    try {
      const res = await fetch(
        `/GetTallasPorCategoriaGenero?id_categoria=${idCategoria}&id_genero=${idGenero}`,
        { credentials: 'include' }
      );

      const data = await res.json();
      select.innerHTML = '';

      if (!data.length) {
        select.innerHTML =
          '<option value="">Talla</option>';
        if (hint) {
          hint.textContent = 'No hay tallas para la categoría y género seleccionados.';
          hint.classList.remove('is-ready');
          hint.classList.add('is-waiting');
          hint.classList.remove('is-hidden');
        }
        return;
      }

      select.innerHTML = '<option value="">Talla</option>';

      data.forEach(t => {
        const opt = document.createElement('option');
        opt.value = t.id_talla;
        opt.textContent = t.valor;
        select.appendChild(opt);
      });
      if (hint) {
        hint.textContent = 'Ya puedes filtrar por talla.';
        hint.classList.remove('is-waiting');
        hint.classList.add('is-ready');
        hint.classList.remove('is-hidden');
        if (hintTallaTimer) clearTimeout(hintTallaTimer);
        hintTallaTimer = setTimeout(() => {
          hint.classList.add('is-hidden');
        }, 3000);
      }
    } catch (e) {
      select.innerHTML =
        '<option value="">Error cargando tallas</option>';
      if (hint) {
        hint.textContent = 'Error al cargar tallas. Intenta de nuevo.';
        hint.classList.remove('is-ready');
        hint.classList.add('is-waiting');
        hint.classList.remove('is-hidden');
      }
    } finally {
      select.disabled = false;
    }
  }

  /* =====================================================
    GENERAR REPORTE
  ===================================================== */

  async function generarReporte() {
    const params = new URLSearchParams();

    // Captura de valores
    const categoria = document.getElementById('filtroCategoria').value;
    const genero    = document.getElementById('filtroGenero').value;
    const producto  = document.getElementById('filtroProducto').value || '';
    const talla     = document.getElementById('filtroTalla').value;
    const estilo    = document.getElementById('filtroEstilo').value;

    // Construcción de URL
    if (categoria) params.append('categoria', categoria);
    if (genero)    params.append('genero', genero);
    if (producto)  params.append('producto', producto);
    if (talla)     params.append('talla', talla);
    if (estilo)    params.append('estilo', estilo);

    // UI - Estado de carga
    const progressBar = document.getElementById('progressBar');
    const btnGenerar = document.getElementById('btnGenerar');
    const errorDiv = document.getElementById('error');
    
    progressBar.style.display = 'flex'; 
    btnGenerar.disabled = true;
    errorDiv.textContent = '';
    console.log("Generando reporte con parámetros:", params.toString());

    try {
      const res = await fetch(`${ENDPOINT}?${params.toString()}`, { credentials: 'include' });

      if (!res.ok) {
        const errorData = await res.json();
        throw new Error(errorData.error || 'Error en el servidor');
      }

      const json = await res.json();

      // Validación de datos recibidos
      if (!json.columns || !json.rows) {
        throw new Error('El servidor no devolvió el formato esperado');
      }

      columnas = json.columns;
      filas = json.rows;
      await marcasProductoPromise;
      aplicarFiltroMarca();

      // Renderizado
      document.getElementById('tableWrapper').style.display = 'block';

    } catch (e) {
      console.error("Error capturado:", e);
      errorDiv.textContent = e.message || 'No se pudo generar el reporte';
      document.getElementById('tableWrapper').style.display = 'none';
    } finally {
      progressBar.style.display = 'none';
      btnGenerar.disabled = false;
    }
  }

  function normalizarFiltro(value) {
    return String(value ?? '').trim().normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLocaleLowerCase('es');
  }

  function aplicarFiltroMarca(showMissingBrand = true) {
    if (!columnas.length) return;
    let filterIssue = false;
    const selectedBrand = document.getElementById('filtroMarca').value;
    if (!selectedBrand) {
      filasFiltradas = [...filas];
    } else {
      const wanted = normalizarFiltro(selectedBrand);
      const hasBrand = columnas.some(column => normalizarFiltro(column).replace(/[^a-z0-9]/g, '').includes('marca'));
      const hasProductId = columnas.some(column => normalizarFiltro(column).replace(/[^a-z0-9]/g, '').includes('idproducto'));
      const hasProductName = columnas.some(column => {
        const key = normalizarFiltro(column).replace(/[^a-z0-9]/g, '');
        return key === 'producto' || key === 'nomproducto' || (key.includes('producto') && !key.includes('id'));
      });
      filasFiltradas = filas.filter(row => normalizarFiltro(marcaDeFila(row)) === wanted);
      if (!hasBrand && !hasProductId && !hasProductName && showMissingBrand) {
        filterIssue = true;
      }
    }

    renderTabla(columnas, filasFiltradas);
    calcularTotales(filasFiltradas);
    document.getElementById('totalRegistros').textContent = `${filasFiltradas.length.toLocaleString('es-CO')} registros`;
    document.getElementById('btnDescargar').disabled = filasFiltradas.length === 0;
    document.getElementById('error').textContent = filterIssue
      ? 'No fue posible aplicar el filtro: el reporte no identifica el producto ni su marca.'
      : '';
  }

  function marcaDeFila(row) {
    const brandColumn = columnas.find(column => normalizarFiltro(column).replace(/[^a-z0-9]/g, '').includes('marca'));
    const idColumn = columnas.find(column => normalizarFiltro(column).replace(/[^a-z0-9]/g, '').includes('idproducto'));
    const productColumn = columnas.find(column => {
      const key = normalizarFiltro(column).replace(/[^a-z0-9]/g, '');
      return key === 'producto' || key === 'nomproducto' || (key.includes('producto') && !key.includes('id'));
    });
    let brand = brandColumn ? row[brandColumn] : null;
    if (!brand && idColumn) brand = marcasPorIdProducto.get(String(row[idColumn]));
    if (!brand && productColumn) {
      const brands = marcasPorNombreProducto.get(normalizarFiltro(row[productColumn]));
      if (brands?.size === 1) brand = [...brands][0];
      else if (brands?.has(document.getElementById('filtroMarca').value)) brand = document.getElementById('filtroMarca').value;
    }
    return brand ?? '';
  }

  function columnasVisibles() {
    return columnas.some(column => normalizarFiltro(column).replace(/[^a-z0-9]/g, '').includes('marca'))
      ? columnas : [...columnas, 'Marca'];
  }


  /* =====================================================
    TABLA
  ===================================================== */
  function renderTabla(columnas, filas) {
    const thead = document.getElementById('thead');
    const tbody = document.getElementById('tbody');

    // 1. Renderizar Encabezados
    thead.innerHTML = '';
    const visibleColumns = columnasVisibles();
    visibleColumns.forEach(col => {
      const th = document.createElement('th');
      th.textContent = col;
      thead.appendChild(th);
    });

    // 2. Renderizar Filas
    tbody.innerHTML = '';
    filas.forEach(row => {
      const tr = document.createElement('tr');
      
      // IMPORTANTE: En lugar de row.forEach, recorremos las columnas 
      // y buscamos ese valor dentro del objeto 'row'
      visibleColumns.forEach(col => {
        const td = document.createElement('td');
        // Accedemos a la propiedad del objeto usando el nombre de la columna
        const value = col === 'Marca' && !Object.prototype.hasOwnProperty.call(row, col)
          ? marcaDeFila(row) : row[col];
        td.textContent = value !== null && value !== undefined && value !== '' ? value : 'N/A';
        tr.appendChild(td);
      });

      tbody.appendChild(tr);
    });
  }


  /* =====================================================
    TOTALES
  ===================================================== */
  function calcularTotales(filas) {
    let totalStock = 0;
    let totalVenta = 0;

    filas.forEach(row => {
      const cantidad = parseLocaleNumber(row["Cantidad"]);
      const totalFila = parseLocaleNumber(row["Total"]);

      totalStock += cantidad;
      totalVenta += totalFila;
    });

    document.getElementById('totalCantidad').textContent = totalStock.toLocaleString('de-DE');
    document.getElementById('totalValor').textContent = '$ ' + totalVenta.toLocaleString('de-DE');
  }

  function parseLocaleNumber(value) {
    if (typeof value === 'number') return Number.isFinite(value) ? value : 0;
    let normalized = String(value ?? '').replace(/[^\d,.-]/g, '');
    const comma = normalized.lastIndexOf(',');
    const dot = normalized.lastIndexOf('.');
    if (comma >= 0 && dot >= 0) {
      normalized = comma > dot
        ? normalized.replace(/\./g, '').replace(',', '.')
        : normalized.replace(/,/g, '');
    } else if (comma >= 0) {
      normalized = /,\d{1,2}$/.test(normalized) ? normalized.replace(',', '.') : normalized.replace(/,/g, '');
    } else if ((normalized.match(/\./g) || []).length > 1) {
      normalized = normalized.replace(/\./g, '');
    }
    const parsed = Number(normalized);
    return Number.isFinite(parsed) ? parsed : 0;
  }


  /* =====================================================
    EXCEL
  ===================================================== */
  function descargarExcel() {
    if (!filasFiltradas.length) return;
    const exportColumns = columnasVisibles();
    const rows = filasFiltradas.map(row => exportColumns.map(column =>
      column === 'Marca' && !Object.prototype.hasOwnProperty.call(row, column) ? marcaDeFila(row) : row[column] ?? ''));
    window.exportToExcel({
      fileName: `reporte-inventario-${new Date().toISOString().slice(0, 10)}.xlsx`,
      sheetName: 'Inventario', columns: exportColumns, rows,
    });
  }

  /* =====================================================
    UTILIDADES
  ===================================================== */
  async function cargarSelect(url, selectId, valueKey, labelKey) {
    try {
      const res = await fetch(url, { credentials: 'include' });
      const data = await res.json();
      const select = document.getElementById(selectId);

      data.forEach(item => {
        const opt = document.createElement('option');
        opt.value = item[valueKey];
        opt.textContent = item[labelKey];
        select.appendChild(opt);
      });
    } catch (e) {
      console.error(`Error cargando ${selectId}`);
    }
  }

  function capitalizar(txt) {
    const normalizado = String(txt)
      .trim()
      .replace(/\s+/g, ' ');

    if (normalizado !== normalizado.toLocaleUpperCase('es')) return normalizado;

    return normalizado.toLocaleLowerCase('es')
      .replace(/^\p{L}/u, letra => letra.toLocaleUpperCase('es'));
  }
