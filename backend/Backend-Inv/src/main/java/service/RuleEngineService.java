package service;

import Invernadero_servidor.invernadero.dto.ComandoActuadorDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import config.MqttGateway;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import model.CatalogoSensor;
import model.Cultivo;
import model.Invernadero;
import model.InvernaderoActuador;
import model.InvernaderoSensor;
import model.LecturaSensor;
import model.Plantacion;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import repository.InvernaderoActuadorRepository;
import repository.PlantacionRepository;

@Service
public class RuleEngineService {

    @Autowired
    private PlantacionRepository plantacionRepository;

    @Autowired
    private InvernaderoActuadorRepository actuadorRepository;

    @Autowired
    private ActuadorService actuadorService;

    @Autowired
    private MqttGateway mqttGateway;

    @Autowired
    private SimpMessagingTemplate messagingTemplate;

    private final ObjectMapper mapper = new ObjectMapper();

    public void evaluarLectura(LecturaSensor lectura) {
        System.out.println("🔥 RULE ENGINE EJECUTANDO");

        InvernaderoSensor invSensor = lectura.getInvernaderoSensor();
        Invernadero invernadero = invSensor.getInvernadero();
        CatalogoSensor tipoSensor = invSensor.getSensor();

        Float valorActual = lectura.getValor();
        String tipoMedicion = tipoSensor.getNombre().toLowerCase();
        Integer idInvernadero = invernadero.getIdInvernadero();

        System.out.println("Sensor: " + tipoMedicion);
        System.out.println("Valor: " + valorActual);

        Cultivo cultivo = obtenerCultivoActivo(idInvernadero);

        if (cultivo == null) {
            return;
        }

        List<InvernaderoActuador> actuadores = actuadorRepository.findAll();

        if (tipoMedicion.contains("temperatura")) {
            evaluarTemperatura(valorActual, cultivo, actuadores, idInvernadero);
        } else if (tipoMedicion.contains("humedad")) {
            evaluarHumedad(valorActual, cultivo, actuadores, idInvernadero);
        } else if (tipoMedicion.contains("luminosidad")) {
            evaluarLuminosidad(valorActual, cultivo, actuadores, idInvernadero);
        } else if (tipoMedicion.contains("co2")) {
            evaluarCO2(valorActual, cultivo, actuadores, idInvernadero);
        }
    }

    private void evaluarTemperatura(Float tempActual, Cultivo cultivo, List<InvernaderoActuador> actuadores, Integer idInvernadero) {
        InvernaderoActuador ventilador = actuadores.stream()
                .filter(a -> a.getActuador().getNombre().toLowerCase().contains("ventilador"))
                .findFirst()
                .orElse(null);

        if (ventilador == null) {
            return;
        }

        if (tempActual > cultivo.getTemperaturaMax()) {
            if (!"ON".equalsIgnoreCase(ventilador.getEstadoOperativo())) {
                actuadorService.cambiarEstado(ventilador.getIdInvActuador(), true);
                enviarComandoMQTT("VENTILADOR", "ON", idInvernadero);

                ventilador.setEstadoOperativo("ON");
                actuadorRepository.save(ventilador);

                enviarEstadoActuador(idInvernadero, "ventilador", "ON");
                System.out.println("🌡️ VENTILADOR ACTIVADO");
            }
        } else if (tempActual <= (cultivo.getTemperaturaMax() - 2.0f)
                && "ON".equalsIgnoreCase(ventilador.getEstadoOperativo())) {

            actuadorService.cambiarEstado(ventilador.getIdInvActuador(), false);
            enviarComandoMQTT("VENTILADOR", "OFF", idInvernadero);

            ventilador.setEstadoOperativo("OFF");
            actuadorRepository.save(ventilador);

            enviarEstadoActuador(idInvernadero, "ventilador", "OFF");
            System.out.println("🌡️ VENTILADOR DESACTIVADO");
        }
    }

    private void evaluarHumedad(Float humActual, Cultivo cultivo, List<InvernaderoActuador> actuadores, Integer idInvernadero) {
        InvernaderoActuador bomba = actuadores.stream()
                .filter(a -> a.getActuador().getNombre().toLowerCase().contains("bomba"))
                .findFirst()
                .orElse(null);

        if (bomba == null) {
            return;
        }

        if (humActual < cultivo.getHumedadMin()) {
            if (!"ON".equalsIgnoreCase(bomba.getEstadoOperativo())) {
                actuadorService.cambiarEstado(bomba.getIdInvActuador(), true);
                enviarComandoMQTT("BOMBA", "ON", idInvernadero);

                bomba.setEstadoOperativo("ON");
                actuadorRepository.save(bomba);

                enviarEstadoActuador(idInvernadero, "bomba", "ON");
                System.out.println("💧 BOMBA ACTIVADA");
            }
        } else if (humActual >= (cultivo.getHumedadMin() + 5.0f)
                && "ON".equalsIgnoreCase(bomba.getEstadoOperativo())) {

            actuadorService.cambiarEstado(bomba.getIdInvActuador(), false);
            enviarComandoMQTT("BOMBA", "OFF", idInvernadero);

            bomba.setEstadoOperativo("OFF");
            actuadorRepository.save(bomba);

            enviarEstadoActuador(idInvernadero, "bomba", "OFF");
            System.out.println("💧 BOMBA DESACTIVADA");
        }
    }

    private void evaluarLuminosidad(Float luzActual, Cultivo cultivo, List<InvernaderoActuador> actuadores, Integer idInvernadero) {
        InvernaderoActuador luz = actuadores.stream()
                .filter(a -> a.getActuador().getNombre().toLowerCase().contains("luz"))
                .findFirst()
                .orElse(null);

        InvernaderoActuador malla = actuadores.stream()
                .filter(a -> a.getActuador().getNombre().toLowerCase().contains("malla"))
                .findFirst()
                .orElse(null);

        if (luz != null) {
            if (luzActual < cultivo.getLuzMin()) {
                if (!"ON".equalsIgnoreCase(luz.getEstadoOperativo())) {
                    actuadorService.cambiarEstado(luz.getIdInvActuador(), true);
                    enviarComandoMQTT("LUZ", "ON", idInvernadero);

                    luz.setEstadoOperativo("ON");
                    actuadorRepository.save(luz);

                    enviarEstadoActuador(idInvernadero, "luz", "ON");
                    System.out.println("💡 LUZ ACTIVADA");
                }
            } else if (luzActual >= (cultivo.getLuzMin() + 10.0f)
                    && "ON".equalsIgnoreCase(luz.getEstadoOperativo())) {

                actuadorService.cambiarEstado(luz.getIdInvActuador(), false);
                enviarComandoMQTT("LUZ", "OFF", idInvernadero);

                luz.setEstadoOperativo("OFF");
                actuadorRepository.save(luz);

                enviarEstadoActuador(idInvernadero, "luz", "OFF");
                System.out.println("💡 LUZ DESACTIVADA");
            }
        }

        if (malla != null) {
            if (luzActual > cultivo.getLuzMax()) {
                if (!"ON".equalsIgnoreCase(malla.getEstadoOperativo())) {
                    actuadorService.cambiarEstado(malla.getIdInvActuador(), true);
                    enviarComandoMQTT("MALLA", "ON", idInvernadero);

                    malla.setEstadoOperativo("ON");
                    actuadorRepository.save(malla);

                    enviarEstadoActuador(idInvernadero, "malla", "ON");
                    System.out.println("☀️ MALLA ACTIVADA");
                }
            } else if (luzActual <= (cultivo.getLuzMax() - 10.0f)
                    && "ON".equalsIgnoreCase(malla.getEstadoOperativo())) {

                actuadorService.cambiarEstado(malla.getIdInvActuador(), false);
                enviarComandoMQTT("MALLA", "OFF", idInvernadero);

                malla.setEstadoOperativo("OFF");
                actuadorRepository.save(malla);

                enviarEstadoActuador(idInvernadero, "malla", "OFF");
                System.out.println("☀️ MALLA DESACTIVADA");
            }
        }
    }

    private void evaluarCO2(Float co2Actual, Cultivo cultivo, List<InvernaderoActuador> actuadores, Integer idInvernadero) {
        InvernaderoActuador extractor = actuadores.stream()
                .filter(a -> a.getActuador().getNombre().toLowerCase().contains("extractor"))
                .findFirst()
                .orElse(null);

        if (extractor == null) {
            return;
        }

        if (co2Actual > cultivo.getCo2Max()) {
            if (!"ON".equalsIgnoreCase(extractor.getEstadoOperativo())) {
                actuadorService.cambiarEstado(extractor.getIdInvActuador(), true);
                enviarComandoMQTT("EXTRACTOR", "ON", idInvernadero);

                extractor.setEstadoOperativo("ON");
                actuadorRepository.save(extractor);

                enviarEstadoActuador(idInvernadero, "extractor", "ON");
                System.out.println("🌫️ EXTRACTOR ACTIVADO");
            }
        } else if (co2Actual <= (cultivo.getCo2Max() - 30.0f)
                && "ON".equalsIgnoreCase(extractor.getEstadoOperativo())) {

            actuadorService.cambiarEstado(extractor.getIdInvActuador(), false);
            enviarComandoMQTT("EXTRACTOR", "OFF", idInvernadero);

            extractor.setEstadoOperativo("OFF");
            actuadorRepository.save(extractor);

            enviarEstadoActuador(idInvernadero, "extractor", "OFF");
            System.out.println("🌫️ EXTRACTOR DESACTIVADO");
        }
    }

    private void enviarEstadoActuador(Integer idInvernadero, String actuador, String estado) {
        Map<String, String> payload = new HashMap<>();
        payload.put(actuador, estado);

        System.out.println("[WS ACTUADOR] Enviando a /topic/actuadores/" + idInvernadero);
        messagingTemplate.convertAndSend("/topic/actuadores/" + idInvernadero, payload);
        System.out.println("[WS ACTUADOR] " + payload + " -> /topic/actuadores/" + idInvernadero);
    }

    private void enviarComandoMQTT(String actuador, String accion, Integer idInvernadero) {
        try {
            ComandoActuadorDTO dto = new ComandoActuadorDTO(actuador, accion);
            String payload = mapper.writeValueAsString(dto);
            String topico = "invernadero/" + idInvernadero + "/comandos";

            mqttGateway.enviarComando(topico, payload);

            System.out.println("[RULE ENGINE MQTT] " + payload + " -> Tópico: " + topico);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private Cultivo obtenerCultivoActivo(Integer idInvernadero) {
        Plantacion plantacion = plantacionRepository
                .findByInvernadero_IdInvernaderoAndEstado(idInvernadero, "ACTIVA")
                .orElse(null);

        if (plantacion == null) {
            System.out.println("⚠️ No hay plantación activa");
            return null;
        }

        System.out.println("🌱 Cultivo activo: " + plantacion.getCultivo().getNombre());
        return plantacion.getCultivo();
    }
}