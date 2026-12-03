-- Reportes de ventas livianos para el MCP (serp_reporte ventas_resumen / ventas_lista) y las páginas de Reportes IA.
-- Base servisofts.compra_venta. La app y el MCP los llaman con compra_venta/reporte/execute_function.
-- Antes las páginas usaban _get_compras_ventas_alvarito (todo el detalle, cuotas y mora; ~2,7 s y ~4,8 MB por mes en
-- Calistenia) y agrupaban en el navegador.
--
-- Comunes:
--   _clase: tipo de producto de la línea (compra_venta_detalle.data->>'tipo_producto'): 'servicio' (planes/paquetes),
--           'inventario' o 'todos'.
--   _key_sucursal: '' = todas.
--   Solo ventas vendidas (state = 'vendido', estado > 0). Fechas por compra_venta.fecha_on (desde y hasta inclusive).
--   neto = cantidad × precio_unitario_base − descuento de la línea − parte del descuento de la venta (repartido entre
--   sus líneas según su importe). Beca = venta con importe > 0 y neto 0 (descuento del 100 %).
--   origen: 'Sistema antiguo' si la venta la migró el sync de Calistenia (observacion 'Sistema antiguo…'), si no 'S-ERP'.

create index concurrently if not exists compra_venta_detalle_key_compra_venta_idx on compra_venta_detalle (key_compra_venta);

-- Totales agrupados. _agrupar: 'total' | 'dia' | 'mes' | 'sucursal' | 'producto' | 'origen'.
create or replace function _reporte_ventas_resumen(_key_empresa varchar, _fecha_inicio varchar, _fecha_fin varchar,
                                                   _clase varchar, _key_sucursal varchar, _agrupar varchar)
returns json language sql stable as $$
with lin as (
    select cv.key, cv.fecha_on, coalesce(cv.key_sucursal, '') as key_sucursal,
           case when coalesce(cv.observacion, '') like 'Sistema antiguo%' then 'Sistema antiguo' else 'S-ERP' end as origen,
           coalesce(d.descripcion, '') as producto, coalesce(d.data->>'tipo_producto', '') as clase,
           coalesce(d.cantidad, 0) as cantidad,
           coalesce(nullif(d.data->>'cupos_suscritos', '')::numeric, 0) as personas,
           coalesce(d.cantidad, 0) * coalesce(d.precio_unitario_base, 0) - coalesce(d.descuento, 0) as bruto,
           coalesce(cv.descuento, 0) as desc_venta
    from compra_venta cv
    join compra_venta_detalle d on d.key_compra_venta = cv.key and d.estado > 0
    where cv.key_empresa = _key_empresa and cv.tipo = 'venta' and cv.state = 'vendido' and cv.estado > 0
      and cv.fecha_on >= _fecha_inicio::date and cv.fecha_on < _fecha_fin::date + 1
      and (coalesce(_key_sucursal, '') = '' or cv.key_sucursal = _key_sucursal)
), lin2 as (
    select *, case when sum(bruto) over (partition by key) > 0 then desc_venta * bruto / sum(bruto) over (partition by key) else 0 end as descuento
    from lin
), sel as (
    select * from lin2 where coalesce(_clase, 'todos') = 'todos' or clase = _clase
), por_venta as (
    select key, sum(bruto) as bruto, sum(bruto - descuento) as neto from sel group by key
)
select coalesce(json_agg(r order by r.grupo), '[]'::json) from (
    select case _agrupar
               when 'dia' then to_char(s.fecha_on, 'YYYY-MM-DD')
               when 'mes' then to_char(s.fecha_on, 'YYYY-MM')
               when 'sucursal' then s.key_sucursal
               when 'producto' then s.producto
               when 'origen' then s.origen
               else 'total' end as grupo,
           count(distinct s.key) as ventas,
           round(sum(s.cantidad)::numeric, 2) as cantidad,
           round(sum(s.personas)::numeric, 0) as personas,
           round(sum(s.bruto)::numeric, 2) as bruto,
           round(sum(s.descuento)::numeric, 2) as descuento,
           round(sum(s.bruto - s.descuento)::numeric, 2) as neto,
           count(distinct s.key) filter (where pv.bruto > 0 and pv.neto <= 0.004) as becas
    from sel s join por_venta pv on pv.key = s.key
    group by 1
) r;
$$;

-- Una fila por venta (solo con sus líneas de la clase pedida), de la más nueva a la más vieja. El MCP pagina.
create or replace function _reporte_ventas_lista(_key_empresa varchar, _fecha_inicio varchar, _fecha_fin varchar,
                                                 _clase varchar, _key_sucursal varchar)
returns json language sql stable as $$
with lin as (
    select cv.key, cv.fecha_on, coalesce(cv.key_sucursal, '') as key_sucursal, coalesce(cv.key_cliente, '') as key_cliente,
           coalesce(nullif(cv.cliente->>'razon_social', ''), '') as cliente, coalesce(cv.tipo_pago, '') as tipo_pago,
           case when coalesce(cv.observacion, '') like 'Sistema antiguo%' then 'Sistema antiguo' else 'S-ERP' end as origen,
           coalesce(d.descripcion, '') as producto, coalesce(d.data->>'tipo_producto', '') as clase, d.fecha_on as d_fecha,
           coalesce(d.cantidad, 0) as cantidad,
           coalesce(nullif(d.data->>'cupos_suscritos', '')::numeric, 0) as personas,
           coalesce(d.cantidad, 0) * coalesce(d.precio_unitario_base, 0) - coalesce(d.descuento, 0) as bruto,
           coalesce(cv.descuento, 0) as desc_venta
    from compra_venta cv
    join compra_venta_detalle d on d.key_compra_venta = cv.key and d.estado > 0
    where cv.key_empresa = _key_empresa and cv.tipo = 'venta' and cv.state = 'vendido' and cv.estado > 0
      and cv.fecha_on >= _fecha_inicio::date and cv.fecha_on < _fecha_fin::date + 1
      and (coalesce(_key_sucursal, '') = '' or cv.key_sucursal = _key_sucursal)
), lin2 as (
    select *, case when sum(bruto) over (partition by key) > 0 then desc_venta * bruto / sum(bruto) over (partition by key) else 0 end as descuento
    from lin
), sel as (
    select * from lin2 where coalesce(_clase, 'todos') = 'todos' or clase = _clase
)
select coalesce(json_agg(r order by r.fecha desc, r.key), '[]'::json) from (
    select key, to_char(min(fecha_on), 'YYYY-MM-DD HH24:MI') as fecha, min(key_sucursal) as key_sucursal,
           min(key_cliente) as key_cliente, min(cliente) as cliente, min(tipo_pago) as tipo_pago, min(origen) as origen,
           string_agg(producto || case when cantidad <> 1 then ' ×' || trim(to_char(cantidad, 'FM999999990.##')) else '' end, ', ' order by d_fecha) as productos,
           round(sum(cantidad)::numeric, 2) as cantidad, round(sum(personas)::numeric, 0) as personas,
           round(sum(bruto)::numeric, 2) as bruto, round(sum(descuento)::numeric, 2) as descuento,
           round(sum(bruto - descuento)::numeric, 2) as neto
    from sel group by key
) r;
$$;
