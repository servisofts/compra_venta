-- Resumen de ventas con filtro opcional por producto (descripción exacta de la línea): para ver en qué sucursales se
-- vendió un producto (agrupar = sucursal, _producto = nombre). Reemplaza a la versión de 6 parámetros (se borra después de
-- publicar el MCP que llama esta). Ver 2026-12-03_reportes_ventas.sql.

-- Totales agrupados (con _producto: '' = todos). _agrupar: 'total' | 'dia' | 'mes' | 'sucursal' | 'producto' | 'origen'.
create or replace function _reporte_ventas_resumen(_key_empresa varchar, _fecha_inicio varchar, _fecha_fin varchar,
                                                   _clase varchar, _key_sucursal varchar, _agrupar varchar, _producto varchar)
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
    select * from lin2 where (coalesce(_clase, 'todos') = 'todos' or clase = _clase)
      and (coalesce(_producto, '') = '' or producto = _producto)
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

