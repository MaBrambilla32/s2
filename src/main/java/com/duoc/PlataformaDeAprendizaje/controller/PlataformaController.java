package com.duoc.PlataformaDeAprendizaje.controller;

import com.duoc.PlataformaDeAprendizaje.model.Curso;
import com.duoc.PlataformaDeAprendizaje.repository.CursoRepository;
import com.duoc.PlataformaDeAprendizaje.repository.InscripcionRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import software.amazon.awssdk.auth.credentials.AwsSessionCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;
import software.amazon.awssdk.core.ResponseBytes;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Paths;
import java.util.List;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

@RestController
@RequestMapping("/api")
public class PlataformaController {

    @Autowired
    private CursoRepository cursoRepository;

    @Autowired
    private InscripcionRepository inscripcionRepository;

    @Value("${aws.s3.bucket-name}")
    private String bucketName;

    @Value("${aws.s3.region}")
    private String awsRegion;

    @Value("${cloud.aws.credentials.access-key}")
    private String accessKey;

    @Value("${cloud.aws.credentials.secret-key}")
    private String secretKey;

    @Value("${cloud.aws.credentials.session-token}")
    private String sessionToken;

    @GetMapping("/cursos")
    public List<Curso> obtenerCursos() {
        return cursoRepository.findAll();
    }

    @PostMapping("/cursos")
    public Curso crearCurso(@RequestBody Curso curso) {
        return cursoRepository.save(curso);
    }

    // Genera el archivo local y lo sube a AWS S3
    @PostMapping("/resumen/{numero}")
    public ResponseEntity<String> crearYSubirResumen(@PathVariable String numero, @RequestBody String datos) {
        String rutaLocal = System.getProperty("java.io.tmpdir") + "/temp-inscripciones/";
        String nombreArchivo = "resumen_" + numero + ".txt";
        
        try {
            File directorio = new File(rutaLocal);
            if (!directorio.exists()) {
                directorio.mkdirs();
            }
            File archivoFisico = new File(directorio, nombreArchivo);
            try (FileWriter writer = new FileWriter(archivoFisico)) {
                writer.write(datos);
            }

            AwsSessionCredentials credentials = AwsSessionCredentials.create(accessKey, secretKey, sessionToken);
            S3Client s3Client = S3Client.builder()
                    .region(Region.of(awsRegion))
                    .credentialsProvider(StaticCredentialsProvider.create(credentials))
                    .build();

            String s3Key = numero + "/" + nombreArchivo;

            PutObjectRequest putObjectRequest = PutObjectRequest.builder()
                    .bucket(bucketName)
                    .key(s3Key)
                    .build();

            s3Client.putObject(putObjectRequest, Paths.get(archivoFisico.getAbsolutePath()));
            s3Client.close();

            return ResponseEntity.ok("¡Éxito total! Archivo guardado localmente en E:/ y subido a AWS S3 en: " + bucketName + "/" + s3Key);
        
        } catch (IOException e) {
            return ResponseEntity.status(500).body("Error en el archivo local: " + e.getMessage());
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al conectar o subir a AWS S3: " + e.getMessage());
        }
    }

    // Endpoint 1 - Descargar el resumen

    @GetMapping("/resumen/{numero}/descargar")
    public ResponseEntity<Resource> descargarResumen(@PathVariable String numero) {
        String nombreArchivo = "resumen_" + numero + ".txt";
        String s3Key = numero + "/" + nombreArchivo;

        try {
            AwsSessionCredentials credentials = AwsSessionCredentials.create(accessKey, secretKey, sessionToken);
            S3Client s3Client = S3Client.builder()
                    .region(Region.of(awsRegion))
                    .credentialsProvider(StaticCredentialsProvider.create(credentials))
                    .build();

            GetObjectRequest getObjectRequest = GetObjectRequest.builder()
                    .bucket(bucketName)
                    .key(s3Key)
                    .build();

            ResponseBytes<GetObjectResponse> objectBytes = s3Client.getObjectAsBytes(getObjectRequest);
            byte[] data = objectBytes.asByteArray();
            s3Client.close();

            ByteArrayResource resource = new ByteArrayResource(data);

            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("application/octet-stream"))
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + nombreArchivo + "\"")
                    .body(resource);

        } catch (NoSuchKeyException e) {
            return ResponseEntity.status(404).body(null);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(null);
        }
    }

    // Endpoint 2 - Borra
    @DeleteMapping("/resumen/{numero}")
    public ResponseEntity<String> eliminarResumen(@PathVariable String numero) {
        String nombreArchivo = "resumen_" + numero + ".txt";
        String s3Key = numero + "/" + nombreArchivo;

        try {
            AwsSessionCredentials credentials = AwsSessionCredentials.create(accessKey, secretKey, sessionToken);
            S3Client s3Client = S3Client.builder()
                    .region(Region.of(awsRegion))
                    .credentialsProvider(StaticCredentialsProvider.create(credentials))
                    .build();

            // Verificar si el objeto existe antes de borrar
            try {
                HeadObjectRequest headObjectRequest = HeadObjectRequest.builder()
                        .bucket(bucketName)
                        .key(s3Key)
                        .build();
                s3Client.headObject(headObjectRequest); 
            } catch (NoSuchKeyException e) {
                s3Client.close();
                return ResponseEntity.status(404).body("Error: El archivo no existe en el bucket S3. No se puede eliminar.");
            }

            DeleteObjectRequest deleteObjectRequest = DeleteObjectRequest.builder()
                    .bucket(bucketName)
                    .key(s3Key)
                    .build();

            s3Client.deleteObject(deleteObjectRequest);
            s3Client.close();

            return ResponseEntity.ok("¡Éxito! El archivo en la ruta [" + s3Key + "] fue eliminado correctamente de S3.");

        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al conectar o borrar en AWS S3: " + e.getMessage());
        }
    }

    // Endpoint 3 - Modificar / Actualizar
    @PutMapping("/resumen/{numero}")
    public ResponseEntity<String> modificarResumen(@PathVariable String numero, @RequestBody String nuevosDatos) {
        // CORREGIDO: Ruta automática universal para que funcione en tu PC (Disco C)
        String rutaLocal = System.getProperty("java.io.tmpdir") + "/temp-inscripciones/";
        String nombreArchivo = "resumen_" + numero + ".txt";
        String s3Key = numero + "/" + nombreArchivo;

        try {
            File directorio = new File(rutaLocal);
            // CORREGIDO: Si la carpeta no existe en tu PC, el código la crea automáticamente
            if (!directorio.exists()) {
                directorio.mkdirs();
            }
            
            File archivoFisico = new File(directorio, nombreArchivo);
            try (FileWriter writer = new FileWriter(archivoFisico)) {
                writer.write(nuevosDatos);
            }

            AwsSessionCredentials credentials = AwsSessionCredentials.create(accessKey, secretKey, sessionToken);
            S3Client s3Client = S3Client.builder()
                    .region(Region.of(awsRegion))
                    .credentialsProvider(StaticCredentialsProvider.create(credentials))
                    .build();

            // Opcional pero recomendado: Añadimos text/plain para S3
            PutObjectRequest putObjectRequest = PutObjectRequest.builder()
                    .bucket(bucketName)
                    .key(s3Key)
                    .contentType("text/plain")
                    .build();

            s3Client.putObject(putObjectRequest, Paths.get(archivoFisico.getAbsolutePath()));
            s3Client.close();

            return ResponseEntity.ok("¡Modificación Exitosa! Se ha sobrescrito el archivo local y en S3 bajo la carpeta: " + s3Key);

        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al modificar el archivo: " + e.getMessage());
        }
    }
}