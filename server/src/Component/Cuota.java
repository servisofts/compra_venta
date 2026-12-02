package Component;

import org.json.JSONArray;
import org.json.JSONObject;
import Servisofts.SPGConect;
import Servisofts.SUtil;
import Servisofts.Server.SSSAbstract.SSSessionAbstract;
import Util.ConectInstance;

public class Cuota {
    public static final String COMPONENT = "cuota";

    public static void onMessage(JSONObject obj, SSSessionAbstract session) {
        switch (obj.getString("type")) {
            case "getAll":
                getAll(obj, session);
                break;
            case "getByKey":
                getByKey(obj, session);
                break;
            case "registro":
                registro(obj, session);
                break;
            case "getPendientes":
                getPendientes(obj, session);
                break;
            case "registroAll":
                registroAll(obj, session);
                break;
            case "editar":
                editar(obj, session);
                break;
            case "editarPlan":
                editarPlan(obj, session);
                break;
        }
    }

    public static void getAll(JSONObject obj, SSSessionAbstract session) {
        try {
            String consulta = "";
            if(obj.has("key_compra_venta")) {
                consulta = "select get_all('" + COMPONENT + "', 'key_compra_venta', '"+obj.getString("key_compra_venta")+"') as json";
            }
            if(obj.has("key_cliente"))  {
                consulta = "select get_cuotas('"+obj.getString("key_cliente")+"','"+obj.getString("key_empresa")+"') as json";
            }
            if(obj.has("key_proveedor")) {
                consulta = "select get_cuotas_proveedor('"+obj.getString("key_proveedor")+"', '"+obj.getString("key_empresa")+"') as json";
            }
            JSONObject data = SPGConect.ejecutarConsultaObject(consulta);
            obj.put("data", data);
            obj.put("estado", "exito");
        } catch (Exception e) {
            obj.put("estado", "error");
            obj.put("error", e.getMessage());
            e.printStackTrace();
        }
    }

    public static void getPendientes(JSONObject obj, SSSessionAbstract session) {
            try {
                String consulta = "select get_cobranzas() as json";
                if(obj.has("key_empresa")){
                    consulta = "select get_cobranzas('"+obj.get("key_empresa")+"') as json";
                }
                JSONObject data = SPGConect.ejecutarConsultaObject(consulta);
                obj.put("data", data);
                obj.put("estado", "exito");
            } catch (Exception e) {
                obj.put("estado", "error");
                obj.put("error", e.getMessage());
                e.printStackTrace();
            }
        }

    public static JSONObject getAll(String key_compra_venta) {
        try {
            String consulta = "select get_all('" + COMPONENT + "', 'key_compra_venta', '"+key_compra_venta+"') as json";
            return SPGConect.ejecutarConsultaObject(consulta);
        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }
    }

    public static void getByKey(JSONObject obj, SSSessionAbstract session) {
        try {
            String consulta = "select get_by_key('" + COMPONENT + "', '" + obj.getString("key") + "') as json";
            JSONObject data = SPGConect.ejecutarConsultaObject(consulta);
            obj.put("data", data);
            obj.put("estado", "exito");
        } catch (Exception e) {
            obj.put("estado", "error");
            obj.put("error", e.getMessage());
            e.printStackTrace();
        }
    }

    public static JSONObject getByKey(String key) {
        try {
            String consulta = "select get_by_key('" + COMPONENT + "', '" + key + "') as json";
            return SPGConect.ejecutarConsultaObject(consulta);
        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }
    }

    public static void registro(JSONObject obj, SSSessionAbstract session) {
        try {
            JSONObject data = obj.getJSONObject("data");
            data.put("key", SUtil.uuid());
            data.put("estado", 1);
            data.put("state", "cotizacion");
            data.put("fecha_on", SUtil.now());
            data.put("key_usuario", obj.getString("key_usuario"));
            data.put("key_servicio", obj.getJSONObject("servicio").getString("key"));

            if(obj.has("key_sucursal")){
                data.put("key_sucursal", obj.getString("key_sucursal"));    
            }
            SPGConect.insertArray(COMPONENT, new JSONArray().put(data));
            obj.put("data", data);
            obj.put("estado", "exito");
        } catch (Exception e) {
            obj.put("estado", "error");
            obj.put("error", e.getMessage());
            e.printStackTrace();
        }
    } 

    /**
     * Reemplaza todas las cuotas de una venta o compra (lo usa la tienda web para pasar la cuota única a N mensuales).
     * En una transacción; no se permite si alguna cuota ya tiene cobros. Las cuotas nuevas heredan del original la
     * cuenta, el tipo de pago, la moneda y el monto base, y tienen que sumar lo mismo.
     */
    public static void registroAll(JSONObject obj, SSSessionAbstract session) {
        ConectInstance con = null;
        try {
            con = new ConectInstance();
            con.Transacction();
            String key_compra_venta = obj.getString("key_compra_venta");
            JSONArray actuales = cuotasActivas(con, key_compra_venta);
            double totalActual = 0;
            for (int i = 0; i < actuales.length(); i++) {
                JSONObject c = actuales.getJSONObject(i);
                if (c.optDouble("cobrado_base", 0) > 0) throw new Exception("La cuota " + c.optString("codigo") + " ya tiene cobros: no se puede reemplazar el plan.");
                totalActual += c.optDouble("monto_base", 0);
            }
            JSONObject original = actuales.length() > 0 ? actuales.getJSONObject(0) : new JSONObject();

            JSONArray data = obj.getJSONArray("data");
            double totalNuevo = 0;
            for (int i = 0; i < data.length(); i++) {
                JSONObject cuota = data.getJSONObject(i);
                for (String k : new String[] { "key_empresa_tipo_pago", "key_cuenta_contable", "key_moneda" }) {
                    if (cuota.optString(k, "").isEmpty() && !original.optString(k, "").isEmpty()) cuota.put(k, original.getString(k));
                }
                if (!cuota.has("monto_base")) cuota.put("monto_base", cuota.optDouble("monto", 0));
                totalNuevo += cuota.optDouble("monto_base", 0);
                cuota.put("key", SUtil.uuid());
                cuota.put("estado", 1);
                cuota.put("key_usuario", obj.getString("key_usuario"));
                cuota.put("key_compra_venta", key_compra_venta);
                cuota.put("fecha_on", SUtil.now());
            }
            if (actuales.length() > 0 && Math.abs(totalNuevo - totalActual) > 0.05) {
                throw new Exception("Las cuotas nuevas suman " + redondear(totalNuevo) + " y la deuda es " + redondear(totalActual) + ".");
            }

            con.ejecutarUpdate("update cuota set estado = 0 where key_compra_venta = '" + key_compra_venta + "' and estado > 0");
            con.insertArray(COMPONENT, data);

            JSONObject compra_venta = new JSONObject();
            compra_venta.put("key", key_compra_venta);
            if (obj.has("periodicidad_medida")) compra_venta.put("periodicidad_medida", obj.getString("periodicidad_medida"));
            if (obj.has("periodicidad_valor")) compra_venta.put("periodicidad_valor", obj.getInt("periodicidad_valor"));
            if (obj.has("porcentaje_interes")) compra_venta.put("porcentaje_interes", obj.getInt("porcentaje_interes"));
            if (obj.has("tipo_pago")) compra_venta.put("tipo_pago", obj.getString("tipo_pago"));
            if (compra_venta.length() > 1) con.editObject("compra_venta", compra_venta);
            con.commit();

            obj.put("data", data);
            obj.put("estado", "exito");
            obj.put("sendAll", true);
        } catch (Exception e) {
            if (con != null) con.rollback();
            obj.put("estado", "error");
            obj.put("error", e.getMessage());
            e.printStackTrace();
        } finally {
            if (con != null) con.close();
        }
    }

    /**
     * Rearma el plan de pagos de una venta o compra a crédito:
     * { key_compra_venta, key_empresa_tipo_pago?, cuotas: [ { fecha: "YYYY-MM-DD", monto_base, descripcion? } ] }.
     * Reemplaza solo las cuotas de crédito sin cobros (las cobradas, aunque sea en parte, quedan como están). Las
     * cuotas nuevas tienen que sumar lo mismo que las reemplazadas; heredan cuenta, tipo de pago y moneda.
     */
    public static void editarPlan(JSONObject obj, SSSessionAbstract session) {
        ConectInstance con = null;
        try {
            con = new ConectInstance();
            con.Transacction();
            String key_compra_venta = obj.getString("key_compra_venta");
            JSONObject cv = con.ejecutarConsultaObject("select to_json(cv.*) as json from compra_venta cv where key = '" + key_compra_venta.replace("'", "") + "'");
            if (cv == null || cv.isEmpty()) throw new Exception("No existe la venta o compra.");
            if (cv.optInt("estado", 0) <= 0) throw new Exception("La venta o compra está anulada.");
            if (obj.has("key_empresa") && !obj.getString("key_empresa").equals(cv.optString("key_empresa"))) throw new Exception("La venta o compra no es de esta empresa.");

            String keyEtp = obj.optString("key_empresa_tipo_pago", "");
            JSONArray actuales = cuotasActivas(con, key_compra_venta);
            JSONArray reemplazar = new JSONArray();
            double total = 0;
            for (int i = 0; i < actuales.length(); i++) {
                JSONObject c = actuales.getJSONObject(i);
                if (c.optDouble("cobrado_base", 0) > 0) continue;
                if (!"credito".equals(c.optString("key_tipo_pago"))) continue;
                if (!keyEtp.isEmpty() && !keyEtp.equals(c.optString("key_empresa_tipo_pago"))) continue;
                reemplazar.put(c);
                total += c.optDouble("monto_base", 0);
            }
            if (reemplazar.length() == 0) throw new Exception("No hay cuotas pendientes sin cobros para reprogramar.");
            JSONObject original = reemplazar.getJSONObject(0);
            for (int i = 1; i < reemplazar.length(); i++) {
                if (!original.optString("key_empresa_tipo_pago").equals(reemplazar.getJSONObject(i).optString("key_empresa_tipo_pago")))
                    throw new Exception("La deuda está en varios tipos de pago crédito: indique key_empresa_tipo_pago.");
            }
            double factor = original.optDouble("monto_base", 0) != 0 ? original.optDouble("monto", 0) / original.getDouble("monto_base") : 1;

            JSONArray pedidas = obj.optJSONArray("cuotas");
            if (pedidas == null && obj.optJSONObject("data") != null) pedidas = obj.getJSONObject("data").optJSONArray("cuotas");
            if (pedidas == null || pedidas.length() == 0) throw new Exception("Falta el plan: cuotas [ { fecha, monto_base } ].");
            if (pedidas.length() > 360) throw new Exception("Máximo 360 cuotas.");

            int numeroBase = con.ejecutarConsultaInt("select count(*) from cuota where key_compra_venta = '" + key_compra_venta + "' and estado > 0") - reemplazar.length();
            JSONArray nuevas = new JSONArray();
            double suma = 0;
            for (int i = 0; i < pedidas.length(); i++) {
                JSONObject p = pedidas.getJSONObject(i);
                String fecha = p.optString("fecha", "");
                if (!fecha.matches("\\d{4}-\\d{2}-\\d{2}.*")) throw new Exception("Cuota " + (i + 1) + ": fecha inválida.");
                double monto = redondear(p.optDouble("monto_base", p.optDouble("monto", 0)));
                if (monto <= 0) throw new Exception("Cuota " + (i + 1) + ": el monto tiene que ser mayor a 0.");
                suma += monto;
                JSONObject c = new JSONObject();
                c.put("key", SUtil.uuid());
                c.put("estado", 1);
                c.put("fecha_on", SUtil.now());
                c.put("fecha", fecha.substring(0, 10));
                c.put("key_usuario", obj.getString("key_usuario"));
                c.put("key_compra_venta", key_compra_venta);
                c.put("key_moneda", original.optString("key_moneda"));
                c.put("key_empresa_tipo_pago", original.optString("key_empresa_tipo_pago"));
                c.put("key_cuenta_contable", original.optString("key_cuenta_contable"));
                c.put("codigo", String.valueOf(numeroBase + i));
                c.put("descripcion", p.optString("descripcion", "").isEmpty() ? "Cuota " + (i + 1) + "/" + pedidas.length() : p.getString("descripcion"));
                c.put("monto_base", monto);
                c.put("monto", redondear(monto * factor));
                c.put("capital", 0);
                c.put("interes", 0);
                nuevas.put(c);
            }
            if (Math.abs(suma - total) > 0.01) {
                throw new Exception("Las cuotas suman " + redondear(suma) + " y la deuda a reprogramar es " + redondear(total) + ".");
            }
            for (int i = 0; i < reemplazar.length(); i++) {
                con.ejecutarUpdate("update cuota set estado = 0 where key = '" + reemplazar.getJSONObject(i).getString("key") + "'");
            }
            con.insertArray(COMPONENT, nuevas);
            con.commit();

            obj.put("data", nuevas);
            obj.put("estado", "exito");
        } catch (Exception e) {
            if (con != null) con.rollback();
            obj.put("estado", "error");
            obj.put("error", e.getMessage());
            e.printStackTrace();
        } finally {
            if (con != null) con.close();
        }
    }

    /** Cuotas activas de la operación con lo cobrado (amortizaciones activas) y la clave del tipo de pago. */
    private static JSONArray cuotasActivas(ConectInstance con, String key_compra_venta) throws Exception {
        JSONArray r = con.ejecutarConsultaArray("""
                select coalesce(array_to_json(array_agg(sq.* order by sq.fecha, sq.codigo)), '[]'::json) as json from (
                    select cuota.*,
                           coalesce((select sum(a.monto_base) from cuota_amortizacion a where a.key_cuota = cuota.key and a.estado > 0), 0) as cobrado_base,
                           case when cuota.descripcion = 'Cuota Contado' then 'contado' else 'credito' end as key_tipo_pago
                    from cuota where cuota.key_compra_venta = '%s' and cuota.estado > 0
                ) sq
                """.formatted(key_compra_venta.replace("'", "")));
        return r == null ? new JSONArray() : r;
    }

    private static double redondear(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    /** Solo fecha (vencimiento), descripción y observación: el monto se cambia con editarPlan. */
    public static void editar(JSONObject obj, SSSessionAbstract session) {
        try {
            // JSONObject aux = getByKey(obj.getJSONObject("data").getString("key"));
            // aux.put("key_compra_venta", JSONObject.getNames(aux)[0]);
            // aux.put("key", SUtil.uuid());
            // aux.put("fecha_on", SUtil.now());
            // SPGConect.insertArray(COMPONENT+"_historico", new JSONArray().put(aux));

            JSONObject pedido = obj.getJSONObject("data");
            JSONObject data = new JSONObject().put("key", pedido.getString("key"));
            for (String k : new String[] { "fecha", "descripcion", "observacion" }) {
                if (pedido.has(k)) data.put(k, pedido.get(k));
            }
            if (data.has("fecha") && !data.optString("fecha").matches("\\d{4}-\\d{2}-\\d{2}.*")) throw new Exception("Fecha inválida.");
            SPGConect.editObject(COMPONENT, data);
            obj.put("data", data);
            obj.put("estado", "exito");
            // obj.put("sendAll", true);


        } catch (Exception e) {
            obj.put("estado", "error");
            obj.put("error", e.getMessage());
            e.printStackTrace();
        }
    }

}
