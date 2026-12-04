-- _get_cartera_cuotas: agrega cv_key_usuario (quién registró la venta/compra) para mostrar la cajera en deudas_cuotas
-- (MCP) y en el reporte «Deudores por mes». Mismos parámetros, mismo tipo de retorno (json): solo suma una columna.
-- Rollback: la misma función sin la línea de cv.key_usuario (definición anterior en la bitácora 2026-12-04).
begin;
CREATE OR REPLACE FUNCTION public._get_cartera_cuotas(_key_empresa character varying, _tipo character varying, _key_cliente character varying DEFAULT ''::character varying, _hasta character varying DEFAULT ''::character varying)
 RETURNS json
 LANGUAGE sql
 STABLE
AS $function$
select coalesce(json_agg(r order by r.vence, r.cv_fecha), '[]'::json) from (
    select cu.key as key_cuota, cu.key_compra_venta, cu.codigo, cu.descripcion, cu.fecha::date as vence,
           cu.key_empresa_tipo_pago, cu.key_moneda, cu.monto, cu.monto_base,
           round((coalesce(cu.monto_base, 0) - coalesce(cu.total_amortizado_base, 0))::numeric, 2) as saldo,
           (current_date - cu.fecha::date) as dias,
           coalesce(nullif(cv.key_cliente, ''), nullif(cv.key_proveedor, ''), '') as key_cliente,
           cv.cliente, cv.descripcion as cv_descripcion, cv.fecha_on as cv_fecha, cv.key_sucursal,
           cv.key_usuario as cv_key_usuario
    from cuota cu
    join compra_venta cv on cv.key = cu.key_compra_venta
    where cv.key_empresa = _key_empresa and cv.tipo = _tipo and cv.estado > 0 and cu.estado > 0
      and coalesce(cu.key_cuenta_contable, '') <> ''
      and coalesce(cu.monto_base, 0) - coalesce(cu.total_amortizado_base, 0) > 0.004
      and (coalesce(_key_cliente, '') = '' or coalesce(nullif(cv.key_cliente, ''), nullif(cv.key_proveedor, ''), '') = _key_cliente)
      and (coalesce(_hasta, '') = '' or cu.fecha::date <= _hasta::date)
) r
$function$;
commit;
