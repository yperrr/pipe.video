import { Injectable } from '@angular/core';
import { Readable } from 'stream';
import ytdl from 'ytdl-core';
import { HttpsProxyAgent } from 'https-proxy-agent';

@Injectable({
  providedIn: 'root'
})
export class YoutubeDlService {

  constructor() { }
  // Remove 'user:pass@' if you don't need to authenticate to your proxy.
  proxyUrl = `${window.location.protocol}//${window.location.host}/YT/api`;
  agent = new HttpsProxyAgent(this.proxyUrl);
  


  public getIdFromURLString(url: string): string {
    var regExp = /^.*((youtu.be\/)|(v\/)|(\/u\/\w\/)|(embed\/)|(watch\?))\??v?=?([^#&?]*).*/;
    var match = url.match(regExp);
    return (match && match[7].length==11)? match[7] : "";
  }

  public getVideoFromId(id: string): Readable {
    const url = `http://www.youtube.com/watch?v=${id}`;
    return ytdl(url, {
      requestOptions: { agent: this.agent },
    });
  }
}
