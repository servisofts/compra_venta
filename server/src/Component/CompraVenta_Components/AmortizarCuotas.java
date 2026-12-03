package Component.CompraVenta_Components;

import org.json.JSONArray;
import org.json.JSONObject;

import Servisofts.SConsole;
import Servisofts.SUtil;
import Servisofts.Contabilidad.AsientoContable;
import Servisofts.Contabilidad.AsientoContableDetalle;
import Servisofts.Contabilidad.AsientoContableTipo;
import Util.ConectInstance;
import Servisofts.Server.SSSAbstract.SSSessionAbstract;

public class AmortizarCuotas {

    public AmortizarCuotas(JSONObject obj, SSSessionAbstract session, String tipoSolicitado) {
        ConectInstance conectInstance = null;
        try {
            conectInstance = new ConectInstance();
            conectInstance.Transacction();

            // Capturar la data devuelta
            JSONObject data = obj.getJSONObject("data");

            // Venta o compra lo decide la compra_venta de las cuotas, no la pantalla: el popup de caja no lo enviaba y
            // los cobros a clientes quedaban como pagos a proveedores (asiento al revés).
            JSONArray tiposCuotas = conectInstance.ejecutarConsultaArray("""
                    select coalesce(array_to_json(array_agg(distinct compra_venta.tipo)), '[]'::json) as json
                    from cuota join compra_venta on compra_venta.key = cuota.key_compra_venta
                    where cuota.key in (select json_array_elements_text('%s')::text)
                    """.formatted(data.getJSONArray("cuotas").toString()));
            if (tiposCuotas.length() > 1) throw new Exception("No se pueden pagar en un mismo movimiento cuotas de compras y de ventas.");
            final String tipo = tiposCuotas.length() == 1 ? tiposCuotas.getString(0) : tipoSolicitado;
            data.put("tipo", tipo);

            AsientoContable  asiento = new AsientoContable(tipo.equals("venta") ? AsientoContableTipo.ingreso : AsientoContableTipo.egreso);
            asiento.descripcion = "Amortización de cuotas";
            asiento.observacion = "Amortización de cuotas";
            asiento.key_empresa = obj.getString("key_empresa");
            asiento.key_usuario = obj.getString("key_usuario");

            JSONObject tiposPago = data.getJSONObject("tipos_pago");
            JSONArray key_cuotas = data.getJSONArray("cuotas");

            // Cada cuota con su venta o compra: cliente (o proveedor) y sucursal van en los tags de cada línea, como en
            // el asiento de la venta, para el filtro por sucursal y el rastro por cliente.
            JSONArray cuotas = conectInstance.ejecutarConsultaArray("""
                    select coalesce(array_to_json(array_agg(sq.* order by sq.fecha, sq.codigo)), '[]'::json) as json from (
                        select cuota.*, cv.key_empresa as cv_key_empresa, cv.estado as cv_estado, cv.key_sucursal as cv_key_sucursal,
                               coalesce(nullif(cv.key_cliente, ''), nullif(cv.key_proveedor, '')) as cv_key_cliente,
                               cv.cliente->>'razon_social' as cv_razon_social,
                               (select count(*) from cuota c2 where c2.key_compra_venta = cv.key and c2.estado > 0) as cv_total_cuotas,
                               (select count(*) from cuota c4 where c4.key_compra_venta = cv.key and c4.estado > 0
                                  and (c4.fecha, c4.codigo) <= (cuota.fecha, cuota.codigo)) as cv_nro_cuota
                        from cuota join compra_venta cv on cv.key = cuota.key_compra_venta
                        where cuota.key in (select json_array_elements_text('%s')::text) and cuota.estado > 0
                    ) sq
                    """.formatted(key_cuotas.toString()));
            if (cuotas.length() != key_cuotas.length()) throw new Exception("Alguna de las cuotas no existe o está anulada.");

            // Glosas con contexto (2026-12-03): "Cobro de cuota 1/3 a PlastFarma (Bs 1.000)" en vez de "Amortización de cuotas".
            java.util.Map<String, String> nombres = new java.util.HashMap<>();
            JSONObject tiposPagosConta = new JSONObject();
            JSONArray keysCompraVenta = new JSONArray();
            java.util.Set<String> sucursales = new java.util.HashSet<>();
            java.util.Set<String> clientes = new java.util.HashSet<>();
            double deudaTotal = 0;

            JSONArray amortizaciones = new JSONArray();
            for (int i = 0; i < cuotas.length(); i++) {
                JSONObject cuota = cuotas.getJSONObject(i);
                if (!cuota.optString("cv_key_empresa").equals(asiento.key_empresa)) throw new Exception("La cuota " + cuota.optString("codigo") + " no es de esta empresa.");
                if (cuota.optInt("cv_estado", 0) <= 0) throw new Exception("La cuota " + cuota.optString("codigo") + " es de una venta o compra anulada.");
                if (cuota.optString("key_cuenta_contable", "").isEmpty()) throw new Exception("La cuota " + cuota.optString("codigo") + " no tiene cuenta contable: corregir el plan de pagos.");

                String key_compra_venta = cuota.getString("key_compra_venta");
                if (!keysCompraVenta.toList().contains(key_compra_venta)) keysCompraVenta.put(key_compra_venta);
                sucursales.add(cuota.optString("cv_key_sucursal", ""));
                clientes.add(cuota.optString("cv_key_cliente", ""));

                double monto = cuota.optDouble("monto", 0);
                double monto_base = cuota.optDouble("monto_base", 0);
                // Monto de la cuota (en su moneda) por cada unidad de moneda base.
                double factor = monto_base != 0 ? monto / monto_base : 1;
                String key_moneda = cuota.optString("key_moneda");

                double deuda_base = redondear(monto_base - cuota.optDouble("total_amortizado_base", 0));
                if (deuda_base <= 0) {
                    SConsole.log("La cuota ya esta pagada ", cuota.optString("key"));
                    continue;
                }
                deudaTotal += deuda_base;

                JSONObject tagsCuota = new JSONObject()
                        .put("key_usuario", obj.getString("key_usuario"))
                        .put("key_empresa", asiento.key_empresa)
                        .put("key_compra_venta", key_compra_venta)
                        .put("key_sucursal", cuota.optString("cv_key_sucursal", ""))
                        .put("key_cliente", cuota.optString("cv_key_cliente", ""));

                for (String key_empresa_tipo_pago : JSONObject.getNames(tiposPago)) {
                    if (deuda_base <= 0) break;
                    JSONObject tipoPago = tiposPago.getJSONObject(key_empresa_tipo_pago);
                    JSONObject empresaTipoPago = tipoPago.getJSONObject("empresa_tipo_pago");
                    double monto_nacional = tipoPago.optDouble("monto_nacional", 0);
                    double monto_extranjera = tipoPago.optDouble("monto_extranjera", monto_nacional);
                    double tipo_cambio_tp = monto_extranjera != 0 ? monto_nacional / monto_extranjera : 1;
                    double monto_gastado_nacional = tipoPago.optDouble("monto_gastado_nacional", 0);
                    double monto_gastado_extranjera = tipoPago.optDouble("monto_gastado_extranjera", 0);

                    double monto_disponible = redondear(monto_nacional - monto_gastado_nacional);
                    if (monto_disponible <= 0) continue;

                    double monto_para_amortizar = Math.min(monto_disponible, deuda_base);
                    double monto_para_amortizar_extranjera = redondear(monto_para_amortizar * factor);

                    JSONObject amort = new JSONObject();
                    amort.put("key", SUtil.uuid());
                    amort.put("key_cuota", cuota.getString("key"));
                    amort.put("estado", 1);
                    amort.put("fecha_on", SUtil.now());
                    amort.put("fecha", SUtil.now());
                    amort.put("key_usuario", obj.getString("key_usuario"));
                    amort.put("descripcion", "Amortización");
                    amort.put("key_moneda", key_moneda);
                    amort.put("key_empresa_tipo_pago", key_empresa_tipo_pago);
                    amort.put("monto", monto_para_amortizar_extranjera);
                    amort.put("monto_base", monto_para_amortizar);
                    amort.put("capital", 0);
                    amort.put("interes", 0);
                    amort.put("key_caja_detalle", tipoPago.optString("key_caja_detalle", null));

                    conectInstance.insertObject("cuota_amortizacion", amort);
                    deuda_base = redondear(deuda_base - monto_para_amortizar);

                    tipoPago.put("monto_gastado_nacional", monto_gastado_nacional + monto_para_amortizar);
                    tipoPago.put("monto_gastado_extranjera", monto_gastado_extranjera + (monto_para_amortizar / tipo_cambio_tp));

                    amortizaciones.put(amort);

                    // Un objeto de tags por línea: AsientoContableDetalle guarda la referencia.
                    JSONObject tags = new JSONObject(tagsCuota.toString())
                            .put("key_cuota", cuota.getString("key"))
                            .put("key_cuota_amortizacion", amort.getString("key"))
                            .put("key_empresa_tipo_pago", key_empresa_tipo_pago);

                    asiento.setDetalle(new AsientoContableDetalle(
                        cuota.getString("key_cuenta_contable"),
                        GlosaCuota.corto((tipo.equals("venta") ? "Cobro cuota " : "Pago cuota ")
                                + GlosaCuota.numero(cuota.optString("cv_nro_cuota", cuota.optString("codigo")), cuota.optInt("cv_total_cuotas", 0))
                                + (nombreDe(cuota, nombres).isEmpty() ? "" : " a " + nombreDe(cuota, nombres))
                                + " – " + empresaTipoPago.getString("descripcion")),
                        tipo.equals("venta")?"haber":"debe",
                        monto_para_amortizar,
                        monto_para_amortizar_extranjera,
                        tags));

                    if(tiposPagosConta.has(key_empresa_tipo_pago)){
                        JSONObject tp = tiposPagosConta.getJSONObject(key_empresa_tipo_pago);
                        tp.put("monto_nacional", tp.optDouble("monto_nacional", 0) + monto_para_amortizar);
                        tp.put("monto_extranjera", tp.optDouble("monto_extranjera", 0) + monto_para_amortizar / tipo_cambio_tp);
                    }else{
                        JSONObject tp = new JSONObject();
                        tp.put("key_cuenta_contable", tipoPago.getString("key_cuenta_contable"));
                        tp.put("descripcion", empresaTipoPago.getString("descripcion"));
                        tp.put("monto_nacional", monto_para_amortizar);
                        tp.put("monto_extranjera", monto_para_amortizar / tipo_cambio_tp);
                        tiposPagosConta.put(key_empresa_tipo_pago, tp);
                    }
                }
                if (deuda_base <= 0) {
                    SConsole.log("La cuota se pago completa", cuota.getString("key"));
                } else {
                    SConsole.log("La cuota se pago parcial aun se debe MN:", deuda_base, cuota.getString("key"));
                }
            }

            if (amortizaciones.length() == 0) throw new Exception("Las cuotas elegidas ya están pagadas.");

            // Lo cobrado no puede superar la deuda: el movimiento de caja se registra por el monto entero y lo que
            // sobre quedaría en caja sin comprobante.
            double sobrante = 0;
            for (String key : JSONObject.getNames(tiposPago)) {
                JSONObject tipoPago = tiposPago.getJSONObject(key);
                sobrante += tipoPago.optDouble("monto_nacional", 0) - tipoPago.optDouble("monto_gastado_nacional", 0);
            }
            if (redondear(sobrante) > 0.01) {
                throw new Exception("El monto ingresado supera la deuda de las cuotas elegidas (" + redondear(deudaTotal) + "). Sobran " + redondear(sobrante) + ".");
            }

            // Encabezado: a quién, qué cuota(s) y cuánto.
            String aQuien = "";
            if (clientes.size() == 1) {
                String n = nombreDe(cuotas.getJSONObject(0), nombres);
                if (!n.isEmpty()) aQuien = " a " + n;
            }
            double totalCobrado = 0;
            for (String key_etp : JSONObject.getNames(tiposPagosConta)) totalCobrado += tiposPagosConta.getJSONObject(key_etp).optDouble("monto_nacional", 0);
            String queCuotas = cuotas.length() == 1
                    ? "de cuota " + GlosaCuota.numero(cuotas.getJSONObject(0).optString("cv_nro_cuota", cuotas.getJSONObject(0).optString("codigo")), cuotas.getJSONObject(0).optInt("cv_total_cuotas", 0))
                    : "de " + cuotas.length() + " cuotas";
            asiento.descripcion = GlosaCuota.corto((tipo.equals("venta") ? "Cobro " : "Pago ") + queCuotas + aQuien
                    + " (Bs " + GlosaCuota.monto(redondear(totalCobrado)) + ")");
            asiento.observacion = asiento.descripcion;

            // Líneas de caja o banco: con el cliente y la sucursal si son los mismos para todas las cuotas.
            JSONObject tagsPago = new JSONObject()
                    .put("key_usuario", obj.getString("key_usuario"))
                    .put("key_empresa", asiento.key_empresa);
            if (sucursales.size() == 1) tagsPago.put("key_sucursal", sucursales.iterator().next());
            if (clientes.size() == 1) tagsPago.put("key_cliente", clientes.iterator().next());
            if (keysCompraVenta.length() == 1) tagsPago.put("key_compra_venta", keysCompraVenta.getString(0));

            for (String key_etp : JSONObject.getNames(tiposPagosConta)) {
                JSONObject tipoPagoConta = tiposPagosConta.getJSONObject(key_etp);
                asiento.setDetalle(new AsientoContableDetalle(
                        tipoPagoConta.getString("key_cuenta_contable"),
                        GlosaCuota.corto((tipo.equals("venta") ? "Cobro de cuotas" : "Pago de cuotas") + aQuien + " – " + tipoPagoConta.getString("descripcion")),
                        tipo.equals("venta")?"debe":"haber",
                        redondear(tipoPagoConta.getDouble("monto_nacional")),
                        redondear(tipoPagoConta.getDouble("monto_extranjera")),
                        new JSONObject(tagsPago.toString()).put("key_empresa_tipo_pago", key_etp)));
            }

            JSONObject response = asiento.enviar();

            if (!response.optString("estado").equals("exito")) {
                throw new Exception(response.getString("error"));
            }

            data.put("keys_compra_venta", keysCompraVenta);
            data.put("asiento_contable", new JSONObject().put("key", asiento.key).put("codigo", asiento.codigo));

            conectInstance.commit();

            obj.put("data", data);
            obj.put("estado", "exito");

        } catch (Exception e) {
            e.printStackTrace();
            obj.put("estado", "error");
            obj.put("error", e.getMessage());
            if (conectInstance != null) {
                conectInstance.rollback();
            }
        } finally {
            if (conectInstance != null) {
                conectInstance.close();
            }
        }
    }

    private static double redondear(double v) {
        return Math.round(v * 100.0) / 100.0;
    }


    /** Nombre del cliente/proveedor de la cuota (una consulta a CRM por compra_venta como mucho). */
    private static String nombreDe(JSONObject cuota, java.util.Map<String, String> nombres) {
        return nombres.computeIfAbsent(cuota.optString("key_compra_venta"),
                k -> GlosaCuota.nombre(cuota.optString("cv_razon_social", ""), cuota.optString("cv_key_cliente", "")));
    }
}
