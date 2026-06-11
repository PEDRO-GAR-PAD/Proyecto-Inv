package mqtt;

import Invernadero_servidor.invernadero.dto.SimulationRealtimeDTO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import model.InvernaderoSensor;
import model.LecturaSensor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.integration.annotation.ServiceActivator;
import org.springframework.integration.mqtt.support.MqttHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import repository.InvernaderoSensorRepository;
import service.LecturaSensorService;
import service.RuleEngineService;
import service.DashboardRealtimeService;

/**
 *
 * @author josue
 */
@Component
public class MqttMessageHandler {

    @Autowired
    private LecturaSensorService lecturaSensorService;

    @Autowired
    private InvernaderoSensorRepository invSensorRepository;

    @Autowired
    private SimpMessagingTemplate messagingTemplate;

    @Autowired
    private RuleEngineService ruleEngine;

    // Inyectamos el servicio que arma el DTO completo para el Front
    @Autowired
    private DashboardRealtimeService dashboardRealtimeService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @ServiceActivator(inputChannel = "mqttInputChannel")
    public void procesarMensaje(Message<?> message) {
        try {
            String payload = message.getPayload().toString();
            JsonNode jsonNode = objectMapper.readTree(payload);

            Integer idInvSensor = jsonNode.get("idInvSensor").asInt();
            Float valor = (float) jsonNode.get("valor").asDouble();
            System.out.println("Payload recibido: " + payload);
            System.out.println("ID recibido: " + idInvSensor);

            InvernaderoSensor sensor = invSensorRepository.findById(idInvSensor).orElse(null);

            if (sensor != null) {
                // 1. Persistencia en Base de Datos
                LecturaSensor nuevaLectura = new LecturaSensor();
                nuevaLectura.setInvernaderoSensor(sensor);
                nuevaLectura.setValor(valor);
                lecturaSensorService.guardar(nuevaLectura);

                // 2. Obtener ID del invernadero al que pertenece este sensor
                Integer idInvernadero = sensor.getInvernadero().getIdInvernadero();

                // 3. MOTOR DE REGLAS (Se ejecuta PRIMERO para que pueda encender/apagar actuadores en BD)
                ruleEngine.evaluarLectura(nuevaLectura);

                // 4. Obtener el estado actualizado completo (incluyendo qué actuadores se acaban de encender)
                SimulationRealtimeDTO estadoActual = dashboardRealtimeService.obtenerRealtime(idInvernadero);                // 5. Tiempo Real (WebSocket) al canal del INVERNADERO (no del sensor)
                String wsTopic = "/topic/invernadero/" + idInvernadero;
                messagingTemplate.convertAndSend(wsTopic, estadoActual);

                System.out.println("🚀 [WS] DTO completo enviado a " + wsTopic);

            } else {
                System.err.println("⚠️ Error: No existe el InvernaderoSensor con ID " + idInvSensor);
            }
        } catch (Exception e) {
            System.err.println("❌ Error: " + e.getMessage());
        }
    }
}
