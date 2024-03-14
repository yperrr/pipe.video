import { Injectable } from '@angular/core';
import { Readable } from 'stream';
import * as ytdl from 'ytdl-core';

@Injectable({
  providedIn: 'root'
})
export class YoutubeDlService {

  constructor() { }

  public getIdFromURLString(url: string): string {
    var regExp = /^.*((youtu.be\/)|(v\/)|(\/u\/\w\/)|(embed\/)|(watch\?))\??v?=?([^#&?]*).*/;
    var match = url.match(regExp);
    return (match && match[7].length==11)? match[7] : "";
  }

  public getVideoFromId(id: string): Readable {
    return ytdl(`http://www.youtube.com/watch?v=${id}`, {
      requestOptions: {
        headers: {
          'Access-Control-Allow-Origin': '*',
          'Access-Control-Allow-Methods': 'GET, POST, PUT, DELETE',
          'Access-Control-Allow-Headers': 'Content-Type',
          'Access-Control-Allow-Credentials': true
        }
      }
    });
  }
}
