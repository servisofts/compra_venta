-- Deudas: _get_cuotas_compras (popup de pago de cuotas, PopupPagoCuota) calculaba monto, saldo y estado de cada cuota
-- con el total del detalle de la venta (cantidad × precio) y no con el monto de la cuota: con 2 o más cuotas cada una
-- valía el total (2 cuotas de 60 sumaban 240) y una venta con varios productos repetía cada cuota por producto.
-- Ahora todo es por cuota: monto/monto_base = la cuota, saldo = cuota − cobros activos, estado Pagado/Pendiente por ese
-- saldo, sub_estado Vencido solo si venció antes de hoy. Mismos nombres de columnas.
-- Originales: 2026-12-02_deudas_cuotas_compras_estado.orig.sql
create or replace function public._get_cuotas_compras(_key_compra_venta character varying)
returns setof character varying language plpgsql as $function$
declare
    respuesta character varying;
begin
    select json_agg(to_json(sq.*) order by sq.vencimiento, sq.numero)
    into respuesta
    from (
        select
            c.key,
            c.key as key_cuota,
            c.key_compra_venta,
            cv.key_moneda,
            c.codigo::int as numero,
            cv.descripcion as descripcion_compra,
            c.descripcion as descripcion_cuota,
            c.descripcion as descripcion,
            c.observacion as observacion_cuota,
            det.descripcion as descripcion_detalle,
            c.fecha as vencimiento,
            c.fecha_pago as fecha_pago,
            c.fecha_on as fecha_cuota,
            cv.fecha_on as fecha_compra,
            c.key_usuario as key_encargado,
            det.cantidad,
            round(det.precio_unitario::numeric, 2) as precio_unitario,
            round(det.precio_unitario_base::numeric, 2) as precio_unitario_base,
            round(coalesce(c.monto, c.monto_base)::numeric, 2) as monto,
            round(c.monto_base::numeric, 2) as monto_base,
            round((c.monto_base / cv.tipo_cambio)::numeric, 2) as monto_cuota,
            round(c.monto_base::numeric, 2) as monto_cuota_base,
            round(c.monto::numeric, 2) as monto_total,
            round(c.monto_base::numeric, 2) as monto_total_base,
            cv.tipo_cambio,
            round(pg.pagado::numeric, 2) as total_amortizado_base,
            round(pg.pagado::numeric, 2) as pago_base,
            round((pg.pagado / cv.tipo_cambio)::numeric, 2) as pago,
            round((c.monto_base - pg.pagado)::numeric, 2) as saldo_base,
            round(((c.monto_base - pg.pagado) / cv.tipo_cambio)::numeric, 2) as saldo2,
            round(((c.monto_base - pg.pagado) / cv.tipo_cambio)::numeric, 2) as saldo3,
            round(((c.monto_base - pg.pagado) / cv.tipo_cambio)::numeric, 2) as saldo,
            case when round((c.monto_base - pg.pagado)::numeric, 2) <= 0 then 'Pagado' else 'Pendiente' end as estado,
            case when round((c.monto_base - pg.pagado)::numeric, 2) <= 0 then 'Pagado'
                 when c.fecha::date < current_date then 'Vencido'
                 else 'Pendiente' end as sub_estado_cuota,
            pg.detalle_pagos
        from cuota c
        join compra_venta cv on cv.key = c.key_compra_venta
        left join lateral (
            select d.descripcion, d.cantidad, d.precio_unitario, d.precio_unitario_base
            from compra_venta_detalle d
            where d.key_compra_venta = cv.key and d.estado > 0
            order by d.fecha_on limit 1
        ) det on true
        left join lateral (
            select coalesce(sum(ca.monto_base), 0) as pagado,
                   coalesce(json_agg(json_build_object(
                       'key_amortizacion', ca.key,
                       'fecha', ca.fecha_on,
                       'pago_base', round(ca.monto_base::numeric, 2),
                       'pago', round((ca.monto_base / cv.tipo_cambio)::numeric, 2),
                       'observacion', ca.observacion,
                       'key_usuario', ca.key_usuario,
                       'estado_pago', 'Procesado'
                   ) order by ca.fecha_on) filter (where ca.key is not null), '[]') as detalle_pagos
            from cuota_amortizacion ca
            where ca.key_cuota = c.key and ca.estado > 0
        ) pg on true
        where c.estado > 0 and c.key_compra_venta = _key_compra_venta
    ) sq;
    return next respuesta;
end;
$function$;
