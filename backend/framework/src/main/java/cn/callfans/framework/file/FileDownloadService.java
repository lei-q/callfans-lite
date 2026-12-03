package cn.callfans.framework.file;

import cn.hutool.core.util.StrUtil;
import org.springframework.http.*;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

@Service
public class FileDownloadService {
    public ResponseEntity<byte[]> downloadMultipleFiles(List<String> filePaths) throws IOException {

        String category = "screenCaps";
        String zipFileName = StrUtil.format("/tmp/{}-{}.zip", category, System.currentTimeMillis());

//        ZipFileCreator.createZipFile(zipFileName, filePaths.toArray(new String[filePaths.size()]));
        ZipFileCreator.zipFolders(filePaths, zipFileName);

        byte[] content;
        try {
            content = Files.readAllBytes(Paths.get(zipFileName));
        } catch (IOException e) {
            e.printStackTrace();
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_OCTET_STREAM);
        headers.setContentDisposition(ContentDisposition.attachment().filename(zipFileName).build());

        return new ResponseEntity<>(content, headers, HttpStatus.OK);

    }
}
