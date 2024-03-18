import { Component } from '@angular/core';
import packageInfo from 'package.json';
import { YoutubeDlService } from '../services/youtube-dl.service';
import { FilesystemService } from '../services/filesystem.service';
import streamToBlob from "stream-to-blob";
import { FormsModule } from '@angular/forms';
import { IonicModule } from '@ionic/angular';

@Component({
    selector: 'app-home',
    templateUrl: 'home.page.html',
    styleUrls: ['home.page.scss'],
    standalone: true,
    imports: [IonicModule, FormsModule],
})
export class HomePage {
  public name = packageInfo.name;
  public version = packageInfo.version;
  public video: string = "https://www.youtube.com/watch?v=e9DfSCk-6Ko";

  constructor(public ytdlService: YoutubeDlService,
              public fsService: FilesystemService) {}

  async downloadVideo(str: string) {
    const id = this.ytdlService.getIdFromURLString(str);
    const read = this.ytdlService.getVideoFromId(id);
    const blob = await streamToBlob(read);
    this.fsService.writeFile(blob);
  }

}
