-- Deudas: cartera de cuentas por cobrar y por pagar (modulos/deudas-plan.md, base servisofts.compra_venta).
-- La app las llama con compra_venta/reporte/execute_function. Todo en moneda base (monto_base) y descontando lo
-- cobrado (cuota_amortizacion activa). Se excluyen las cuotas sin cuenta contable (planes viejos que no se pueden
-- cobrar) y las de operaciones anuladas.

-- Por cliente (venta) o proveedor (compra): saldo y antigüedad por días de vencido a la fecha de corte.
-- _tipo: 'venta' | 'compra'. _key_sucursal: '' = todas.
create or replace function _get_cartera(_key_empresa varchar, _tipo varchar, _fecha_corte varchar, _key_sucursal varchar default '')
returns json language sql stable as $$
with pend as (
    select coalesce(nullif(cv.key_cliente, ''), nullif(cv.key_proveedor, ''), '') as key_cliente,
           cv.cliente, cv.fecha_on as cv_fecha, cu.fecha::date as vence,
           round((coalesce(cu.monto_base, 0) - coalesce((
               select sum(a.monto_base) from cuota_amortizacion a
               where a.key_cuota = cu.key and a.estado > 0 and a.fecha_on::date <= _fecha_corte::date), 0))::numeric, 2) as saldo
    from cuota cu
    join compra_venta cv on cv.key = cu.key_compra_venta
    where cv.key_empresa = _key_empresa and cv.tipo = _tipo and cv.estado > 0 and cu.estado > 0
      and coalesce(cu.key_cuenta_contable, '') <> ''
      and cv.fecha_on::date <= _fecha_corte::date
      and (coalesce(_key_sucursal, '') = '' or cv.key_sucursal = _key_sucursal)
), pend2 as (
    select *, (_fecha_corte::date - vence) as dias from pend where saldo > 0.004
), ult as (
    select coalesce(nullif(cv.key_cliente, ''), nullif(cv.key_proveedor, ''), '') as key_cliente, max(a.fecha_on) as ultimo_cobro
    from cuota_amortizacion a join cuota cu on cu.key = a.key_cuota join compra_venta cv on cv.key = cu.key_compra_venta
    where cv.key_empresa = _key_empresa and cv.tipo = _tipo and a.estado > 0 and a.descripcion = 'Amortización'
    group by 1
)
select coalesce(json_agg(r order by r.saldo desc), '[]'::json) from (
    select p.key_cliente,
           (array_agg(p.cliente order by p.cv_fecha desc))[1] as cliente,
           sum(p.saldo) as saldo,
           coalesce(sum(p.saldo) filter (where p.dias <= 0), 0) as por_vencer,
           coalesce(sum(p.saldo) filter (where p.dias between 1 and 30), 0) as vencido_1_30,
           coalesce(sum(p.saldo) filter (where p.dias between 31 and 60), 0) as vencido_31_60,
           coalesce(sum(p.saldo) filter (where p.dias between 61 and 90), 0) as vencido_61_90,
           coalesce(sum(p.saldo) filter (where p.dias > 90), 0) as vencido_90,
           coalesce(sum(p.saldo) filter (where p.dias > 0), 0) as vencido,
           count(*) as cuotas,
           count(*) filter (where p.dias > 0) as cuotas_vencidas,
           greatest(max(p.dias), 0) as dias_mora,
           min(p.vence) filter (where p.dias > 0) as vencida_desde,
           min(p.vence) filter (where p.dias <= 0) as proximo_vencimiento,
           max(u.ultimo_cobro) as ultimo_cobro
    from pend2 p left join ult u on u.key_cliente = p.key_cliente
    group by p.key_cliente
) r
$$;

-- Cuotas pendientes hoy, con su saldo y días de vencido. _key_cliente: '' = todos. _hasta: '' = todas; si no, solo las
-- que vencen hasta esa fecha (pantalla de vencimientos).
create or replace function _get_cartera_cuotas(_key_empresa varchar, _tipo varchar, _key_cliente varchar default '', _hasta varchar default '')
returns json language sql stable as $$
select coalesce(json_agg(r order by r.vence, r.cv_fecha), '[]'::json) from (
    select cu.key as key_cuota, cu.key_compra_venta, cu.codigo, cu.descripcion, cu.fecha::date as vence,
           cu.key_empresa_tipo_pago, cu.key_moneda, cu.monto, cu.monto_base,
           round((coalesce(cu.monto_base, 0) - coalesce(cu.total_amortizado_base, 0))::numeric, 2) as saldo,
           (current_date - cu.fecha::date) as dias,
           coalesce(nullif(cv.key_cliente, ''), nullif(cv.key_proveedor, ''), '') as key_cliente,
           cv.cliente, cv.descripcion as cv_descripcion, cv.fecha_on as cv_fecha, cv.key_sucursal
    from cuota cu
    join compra_venta cv on cv.key = cu.key_compra_venta
    where cv.key_empresa = _key_empresa and cv.tipo = _tipo and cv.estado > 0 and cu.estado > 0
      and coalesce(cu.key_cuenta_contable, '') <> ''
      and coalesce(cu.monto_base, 0) - coalesce(cu.total_amortizado_base, 0) > 0.004
      and (coalesce(_key_cliente, '') = '' or coalesce(nullif(cv.key_cliente, ''), nullif(cv.key_proveedor, ''), '') = _key_cliente)
      and (coalesce(_hasta, '') = '' or cu.fecha::date <= _hasta::date)
) r
$$;

-- Índices: cuota, cuota_amortizacion y compra_venta solo tenían la clave primaria (cada consulta de cuotas recorría la
-- tabla entera).
create index if not exists cuota_key_compra_venta_idx on cuota (key_compra_venta);
create index if not exists cuota_amortizacion_key_cuota_idx on cuota_amortizacion (key_cuota);
create index if not exists compra_venta_key_empresa_tipo_idx on compra_venta (key_empresa, tipo);
