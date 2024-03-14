import { Injectable } from '@angular/core';
import { Filesystem, Directory, Encoding } from '@capacitor/filesystem';

@Injectable({
  providedIn: 'root'
})
export class FilesystemService {

  constructor() { }

  public async writeFile (data: string | Blob, path = 'secrets/text.txt') {
    await Filesystem.writeFile({
      path, data, directory: Directory.Documents, encoding: Encoding.UTF8
    });

    console.log(`File wrote to path ${path}:` + data)
  };
  
  public async readFile (path = 'secrets/text.txt') {
    const contents = await Filesystem.readFile({
      path, directory: Directory.Documents, encoding: Encoding.UTF8
    });
  
    console.log('File read:', contents);
  };
  
  public async deleteFile (path = 'secrets/text.txt') {
    await Filesystem.deleteFile({
      path, directory: Directory.Documents,
    });
    
    console.log(`File from path ${path} deleted.`);
  };
  
  public async readFilePath (path = 'secrets/text.txt') {
    const contents = await Filesystem.readFile({
      path: `file://${path}`,
    });
  
    console.log(`File read from path ${path}:`, contents);
  };
}
